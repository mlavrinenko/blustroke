//! The `proto` GATT service, its pairing-state machine and the bonded-only
//! write gate.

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

#[gatt_service(uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1")]
struct ProtoService {
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e2",
        write,
        write_without_response
    )]
    rx: heapless::Vec<u8, 251>,
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e3",
        read,
        value = proto::version_bytes(proto::PROTOCOL_VERSION)
    )]
    version: [u8; 4],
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

struct Session {
    open: bool,
    armed: bool,
    armed_at: Instant,
    window_open: bool,
    window_started: Instant,
    bondable: bool,
    paired_no_bond: bool,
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

    if session.armed && session.armed_at.elapsed().as_millis() >= ARM_TIMEOUT_MS {
        session.armed = false;
    }

    if session.armed && session.open && !session.window_open && !has_bond() {
        session.window_open = true;
        session.window_started = Instant::now();
        session.armed = false;
    }
    if session.window_open && session.window_started.elapsed().as_millis() >= FRESH_WINDOW_MS {
        session.window_open = false;
    }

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
