//! The `proto` GATT service, its pairing-state machine and the bonded-only
//! write gate.
//!
//! The dongle owns the bond truth, and the central owns the fresh pairing: the
//! dongle publishes one state byte on `...b7e4` (read and notify) and takes one
//! command byte on `...b7e5` (write). The app arms the next fresh-pair window;
//! pressing SW1 opens it (`01`), and the app then calls `createBond()` once,
//! while the window is open. Android's own central-initiated pairing shows one
//! dialog; a peripheral Security Request would add its consent step on top.
//! Only a stored bond is resumed by the dongle itself. The state byte is
//! derived from the same checks that gate RX writes ([`authorized`]), so
//! `Bonded` cannot lie about the peer.

use embassy_futures::select::{Either, select};
use embassy_nrf::gpio::Input;
use embassy_time::{Instant, Timer};
use proto::{PairingCommand, PairingState};
use trouble_host::prelude::*;

use crate::led::Green;
use crate::store::BondStore;

use super::BUTTON_POLL_MS;
use super::frames::{FrameReceiver, release_all};
use super::pairing::{clear_bond, has_bond, store_bond};

#[gatt_server]
pub(crate) struct Server {
    proto: ProtoService,
}

/// The `proto` GATT service; the macro takes literal UUIDs, so the values here
/// mirror the crate's constants and readers discover them from the table.
#[gatt_service(uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1")]
struct ProtoService {
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e2",
        write,
        write_without_response
    )]
    rx: heapless::Vec<u8, 251>,
    /// Read-only protocol version, the shared `proto` version frame.
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e3",
        read,
        value = proto::version_bytes(proto::PROTOCOL_VERSION)
    )]
    version: [u8; 4],
    /// The dongle's pairing state, the app's only bond source.
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e4",
        read,
        notify,
        value = [0u8; 1]
    )]
    pairing_state: [u8; 1],
    /// DISARM / RESUME / ARM from the app. Deliberately unauthenticated: ARM
    /// only matters while SW1 is physically pressed, and RESUME only asks for
    /// a link this peer must already hold the bond to.
    #[characteristic(uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e5", write)]
    pairing_control: [u8; 1],
}

/// The handles a served `clear-bond` frame needs: the stack that owns
/// trouble's copy of the bond, the flash store and the green confirmation
/// LED. Bundled so [`gatt_events_task`] stays within the argument budget.
pub(super) struct BondClear<'s, 'v, C: Controller> {
    pub(super) stack: &'s Stack<'v, C, DefaultPacketPool>,
    pub(super) store: &'s BondStore,
    pub(super) green: &'static Green,
}

/// How long the app's ARM command stays valid. The app arms, prompts for SW1
/// and disarms when it gives up; this is the backstop for an app that never
/// does, so a stale arm cannot fire a window minutes later.
const ARM_TIMEOUT_MS: u64 = 60_000;

/// How long the fresh-pair window stays open once SW1 opens it. The app calls
/// `createBond()` within a tick of seeing `01`, and the central's Pairing
/// Request follows immediately; 30 s is the peer's own SMP budget.
const FRESH_WINDOW_MS: u64 = 30_000;

/// Everything the pairing state machine tracks for one connection.
struct Session {
    /// SW1 is held right now.
    open: bool,
    /// The app permitted one fresh-pair window; expires after
    /// [`ARM_TIMEOUT_MS`].
    armed: bool,
    armed_at: Instant,
    /// SW1 opened the fresh-pair window; the central may pair until it
    /// expires or a pairing completes.
    window_open: bool,
    window_started: Instant,
    /// The bondable flag as last applied to the connection.
    bondable: bool,
    /// A pairing on this link completed with `bond: None` for a peer that
    /// holds no bond: the peer paired and this side stored nothing.
    paired_no_bond: bool,
    /// The last state byte published, so a tick only notifies on a change.
    last_state: Option<u8>,
}

impl Session {
    fn new() -> Self {
        Self {
            open: false,
            armed: false,
            armed_at: Instant::now(),
            window_open: false,
            window_started: Instant::now(),
            bondable: false,
            paired_no_bond: false,
            last_state: None,
        }
    }
}

/// The bonded-only write gate. Trouble has no permission level that means
/// "bonded": `EncryptionRequired` is satisfied by unauthenticated Just Works,
/// so the bond check is ours.
fn authorized(conn: &GattConnection<'_, '_, DefaultPacketPool>) -> bool {
    let raw = conn.raw();
    raw.is_bonded_peer() && raw.security_level().is_ok_and(|level| level.encrypted())
}

/// The state byte the app sees, derived from the same checks the write gate
/// uses so the two cannot disagree.
fn derive(session: &Session, conn: &GattConnection<'_, '_, DefaultPacketPool>) -> u8 {
    let raw = conn.raw();
    let state = if raw.is_bonded_peer() {
        if raw.security_level().is_ok_and(|level| level.encrypted()) {
            PairingState::Bonded
        } else {
            PairingState::Resume
        }
    } else if session.paired_no_bond {
        PairingState::PairedNoBond
    } else if has_bond() {
        PairingState::Foreign
    } else if session.window_open {
        PairingState::WindowOpen
    } else {
        PairingState::Unbonded
    };
    state.as_byte()
}
/// Advances the pairing state machine once: applies SW1, opens the fresh-pair
/// window the app armed, expires an unused arm or an unpaired window, and
/// republishes a changed state byte.
async fn tick<C: Controller>(
    session: &mut Session,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    button: &Input<'static>,
    server: &Server<'_>,
    stack: &Stack<'_, C, DefaultPacketPool>,
) {
    session.open = button.is_low();

    // An ARM the app never used expires: a stale arm must not open a window
    // long after the app stopped waiting.
    if session.armed && session.armed_at.elapsed().as_millis() >= ARM_TIMEOUT_MS {
        session.armed = false;
    }

    // SW1 opens the fresh-pair window. The central pairs: the app calls
    // `createBond()` once it sees the opening state, so no Security Request
    // comes from here and Android shows its own single dialog. The window is
    // latched for the attempt because the peer samples the bonding bit when
    // its Pairing Request arrives.
    if session.armed && session.open && !session.window_open && !has_bond() {
        session.window_open = true;
        session.window_started = Instant::now();
        session.armed = false;
    }
    if session.window_open && session.window_started.elapsed().as_millis() >= FRESH_WINDOW_MS {
        session.window_open = false;
    }

    // Bondable while SW1 is held (the host-side BlueZ flow pairs that way)
    // or while the window the app opened is live.
    let bondable = session.open || session.window_open;
    if bondable != session.bondable {
        let _ = conn.raw().set_bondable(bondable);
        session.bondable = bondable;
    }

    let state = derive(session, conn);
    if session.last_state != Some(state) {
        session.last_state = Some(state);
        let bytes: &[u8] = &[state];
        let _ = server
            .write_and_notify(stack, server.proto.pairing_state.handle, bytes)
            .await;
    }
}

/// Handles each connection's GATT events until it disconnects. The 20 ms tick
/// owns SW1 and the fresh-pair window; the only Security Request this task
/// sends is the app's explicit RESUME for a stored bond.
pub(super) async fn gatt_events_task<C: Controller>(
    server: &Server<'_>,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    frames: &mut FrameReceiver,
    bonds: &BondClear<'_, '_, C>,
    button: &Input<'static>,
) -> Result<(), Error> {
    let rx_handle = server.proto.rx.handle;
    let control_handle = server.proto.pairing_control.handle;
    let mut session = Session::new();
    loop {
        match select(conn.next(), Timer::after_millis(BUTTON_POLL_MS)).await {
            Either::First(GattConnectionEvent::Disconnected { .. }) => {
                // The safety net: whatever the peer left queued is followed by
                // a release, so a dropped link cannot hold a key down.
                release_all().await;
                return Ok(());
            }
            // Never log the bond; only its presence matters here. Persist
            // before publishing it, so a reset right after a pairing still
            // finds it on flash.
            Either::First(GattConnectionEvent::PairingComplete {
                bond: Some(bond), ..
            }) => {
                bonds.store.save(&bond).await;
                store_bond(bond);
                session.paired_no_bond = false;
                session.window_open = false;
            }
            Either::First(GattConnectionEvent::PairingComplete { bond: None, .. }) => {
                // The silent-resume path emits this too (there is no
                // PairingRequest whose AuthReq could carry bonding), so read
                // "the peer stored nothing" only when no bond matches it.
                session.paired_no_bond = !conn.raw().is_bonded_peer();
                session.window_open = false;
            }
            Either::First(GattConnectionEvent::PairingFailed(_)) => {
                // A failed pairing closes the window; the app reports it and
                // arms again on the next attempt.
                session.window_open = false;
                session.armed = false;
            }
            Either::First(GattConnectionEvent::Gatt { event }) => {
                let reply = match event {
                    GattEvent::Write(event) if event.handle() == control_handle => {
                        match event
                            .with_data(|_offset, data| data.first().copied())
                            .and_then(PairingCommand::from_byte)
                        {
                            Some(PairingCommand::Arm) => {
                                session.armed = true;
                                session.armed_at = Instant::now();
                                event.accept()
                            }
                            Some(PairingCommand::Disarm) => {
                                session.armed = false;
                                event.accept()
                            }
                            Some(PairingCommand::Resume) => {
                                if has_bond() {
                                    let _ = conn.raw().request_security();
                                }
                                event.accept()
                            }
                            None => event.reject(AttErrorCode::VALUE_NOT_ALLOWED),
                        }
                    }
                    GattEvent::Write(event) if event.handle() == rx_handle => {
                        if !authorized(conn) || session.paired_no_bond {
                            conn.raw().disconnect();
                            event.reject(AttErrorCode::INSUFFICIENT_AUTHENTICATION)
                        } else {
                            let appended = event.with_data(|_offset, data| frames.append(data));
                            if appended {
                                frames.drain().await;
                                // The clear runs before the ATT reply, so
                                // "write acknowledged" means the bond is gone.
                                if frames.take_clear_bond() {
                                    clear_bond(bonds.stack, bonds.store, bonds.green).await;
                                }
                                event.accept()
                            } else {
                                event.reject(AttErrorCode::UNLIKELY_ERROR)
                            }
                        }
                    }
                    _ => event.accept(),
                };
                if let Ok(reply) = reply {
                    let _ = reply.send().await;
                }
            }
            Either::First(_) | Either::Second(()) => {}
        }
        tick(&mut session, conn, button, server, bonds.stack).await;
    }
}
