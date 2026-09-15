//! The `proto` GATT service, its pairing-state machine and the bonded-only
//! write gate.
//!
//! The dongle owns pairing. It publishes one state byte on `...b7e4` (read and
//! notify) and takes one command byte on `...b7e5` (write): the app arms the
//! next fresh-pair attempt, presses SW1, and follows notifications — it never
//! calls `createBond`. The state byte is derived from the same checks that
//! gate RX writes ([`authorized`]), so `Bonded` cannot lie about the peer.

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
pub(super) struct Server {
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

/// A fresh-pair window, once opened, stays open this long: the peer samples
/// the bonding bit when its PairingRequest arrives, which can be after SW1 is
/// released, and trouble's own SMP timer gives up at 30 s.
const ATTEMPT_TIMEOUT_MS: u64 = 30_000;

/// Everything the pairing state machine tracks for one connection.
struct Session {
    /// SW1 is held right now.
    open: bool,
    /// The app permitted one fresh-pair attempt.
    armed: bool,
    /// A fresh-pair attempt is in flight.
    attempt_active: bool,
    attempt_started: Instant,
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
            attempt_active: false,
            attempt_started: Instant::now(),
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
    } else if session.attempt_active {
        PairingState::WindowOpen
    } else {
        PairingState::Unbonded
    };
    state.as_byte()
}

/// Advances the pairing state machine once: applies SW1, starts the fresh-pair
/// attempt the app armed, keeps the window latched for the attempt, ends one
/// that outlived its budget, and republishes a changed state byte.
async fn tick<C: Controller>(
    session: &mut Session,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    button: &Input<'static>,
    server: &Server<'_>,
    stack: &Stack<'_, C, DefaultPacketPool>,
) {
    session.open = button.is_low();
    let bondable = session.open || session.attempt_active;
    if bondable != session.bondable {
        let _ = conn.raw().set_bondable(bondable);
        session.bondable = bondable;
    }

    // The one fresh-pair request: the app armed it and SW1 is down. bondable
    // was applied above, so the Security Request carries the bonding bit the
    // peer samples when its PairingRequest arrives.
    if session.armed
        && session.open
        && !session.attempt_active
        && !has_bond()
        && conn.raw().request_security().is_ok()
    {
        session.attempt_active = true;
        session.attempt_started = Instant::now();
        session.armed = false;
    }

    // Trouble's sticky per-connection `smp_timeout` leaves the link deaf and
    // emits no `PairingFailed`, so an attempt that outlives its budget ends
    // by disconnecting; the app sees the drop and reports it.
    if session.attempt_active && session.attempt_started.elapsed().as_millis() >= ATTEMPT_TIMEOUT_MS
    {
        session.attempt_active = false;
        session.armed = false;
        conn.raw().disconnect();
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
/// owns the pairing window, so every `request_security` runs inside this
/// connection's event loop.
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
                session.attempt_active = false;
            }
            Either::First(GattConnectionEvent::PairingComplete { bond: None, .. }) => {
                // The silent-resume path emits this too (there is no
                // PairingRequest whose AuthReq could carry bonding), so read
                // "the peer stored nothing" only when no bond matches it.
                session.paired_no_bond = !conn.raw().is_bonded_peer();
                session.attempt_active = false;
            }
            Either::First(GattConnectionEvent::PairingFailed(_)) => {
                // A real SMP failure ends the attempt. Trouble's own 30 s
                // timeout is not reported, so the tick watchdog owns that.
                session.attempt_active = false;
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
