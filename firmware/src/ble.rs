//! The BLE half of the gate: a trouble-host peripheral that advertises the
//! proto service and accepts frames only over a bonded, encrypted link, plus
//! the SW1 pairing window that makes bonding possible.
//!
//! Security model:
//! - A frame is accepted only when the peer is both bonded and encrypted.
//!   Trouble's `PermissionLevel::EncryptionRequired` does not say that:
//!   unauthenticated Just Works satisfies it and there is no bonded
//!   permission level, so the check is ours (`authorized`).
//! - Bonding is possible only while SW1 (`P1.06`, active low, internal
//!   pull-up) is held: `set_bondable(true)` opens the window on the live
//!   connection and a release closes it. A long press (>= 3 s) forgets the
//!   in-RAM bond.
//! - The in-RAM bond is the app's own copy of `BondInformation`; trouble
//!   keeps the copy it encrypts with in `HostResources`. It is seeded from
//!   [`crate::store`] before the first advertisement and written back when a
//!   pairing completes, so it survives a reboot; a long press erases both
//!   copies.
//! - Advertising must not start before the control runner has seeded the
//!   security RNG, see [`wait_for_seeded`].

use core::cell::RefCell;

use embassy_futures::join::join;
use embassy_futures::select::select;
use embassy_nrf::gpio::{Input, Level, Output};
use embassy_sync::blocking_mutex::Mutex;
use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_sync::channel::{Channel, Receiver};
use embassy_time::Timer;
use proto::{DecodeError, Frame, MAX_FRAME_LEN, MAX_TEXT_LEN, Stroke, UsEnglish, plan};
use trouble_host::prelude::*;

use crate::store::BondStore;

/// Largest plan `proto::diff::plan` can emit: every old character backspaced
/// plus every new character typed, one stroke each on `UsEnglish`.
const MAX_PLAN_STROKES: usize = 2 * MAX_TEXT_LEN;

/// Bytes of an encoded frame plus its two-byte length prefix.
const FRAME_BUF_LEN: usize = MAX_FRAME_LEN + 2;

/// Commands waiting to be typed. Sized so one maximum plan fits without loss.
const STROKE_QUEUE: usize = MAX_PLAN_STROKES;

/// One item for the USB keyboard task. A release-all travels through the same
/// queue as the strokes, so it cannot overtake a plan already being typed and
/// a disconnect's safety release lands after the strokes it must follow.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(crate) enum KeyboardCommand {
    /// Type one planned stroke.
    Stroke(Stroke),
    /// Write an all-zero boot report, releasing every key.
    ReleaseAll,
}

/// How often SW1 is sampled; also the debounce quantum for the window and the
/// long-press timer.
const BUTTON_POLL_MS: u64 = 20;

/// A press at least this long forgets the current bond, in RAM and on flash.
const LONG_PRESS_MS: u64 = 3_000;

/// On/off time of each of the three green blinks confirming a clear.
const BLINK_MS: u64 = 100;

/// How long to wait before retrying advertising or the seed handshake.
const RETRY_MS: u64 = 500;

/// The board pins the BLE half drives: SW1 and the two status LEDs. One struct
/// keeps [`run`] under the too-many-arguments lint and names each role once.
pub(crate) struct Controls {
    /// SW1 (`P1.06`), active low with an internal pull-up.
    pub(crate) button: Input<'static>,
    /// LD2 blue (`P0.12`), the pairing-window indicator.
    pub(crate) blue: Output<'static>,
    /// LD1 green (`P0.06`), the clear confirmation.
    pub(crate) green: Output<'static>,
}

static STROKES: Channel<CriticalSectionRawMutex, KeyboardCommand, STROKE_QUEUE> = Channel::new();

/// The single in-RAM bond. Trouble's security manager keeps its own copy
/// inside `HostResources`; this one is the app's, so it can be dropped on a
/// long press and re-added before advertising. Never log it: its
/// `Debug`/defmt implementations render the raw LTK.
static BOND: Mutex<CriticalSectionRawMutex, RefCell<Option<BondInformation>>> =
    Mutex::new(RefCell::new(None));

/// The receiving half of the command queue, owned by the USB keyboard task.
pub(crate) type KeyboardReceiver =
    Receiver<'static, CriticalSectionRawMutex, KeyboardCommand, STROKE_QUEUE>;

pub(crate) fn keyboard_receiver() -> KeyboardReceiver {
    STROKES.receiver()
}

/// Accumulates `proto` frames written to the RX characteristic and turns each
/// text snapshot into HID strokes.
struct FrameReceiver {
    buffer: heapless::Vec<u8, FRAME_BUF_LEN>,
    shadow: heapless::String<MAX_TEXT_LEN>,
}

impl FrameReceiver {
    fn new() -> Self {
        Self {
            buffer: heapless::Vec::new(),
            shadow: heapless::String::new(),
        }
    }

    /// Appends one ATT write payload. Returns false only if the payload
    /// cannot fit even an empty accumulation buffer.
    fn append(&mut self, data: &[u8]) -> bool {
        if self.buffer.extend_from_slice(data).is_err() {
            self.buffer.clear();
            if self.buffer.extend_from_slice(data).is_err() {
                return false;
            }
        }
        true
    }

    /// Drains every complete frame the buffer now holds. Waits for the USB
    /// task to finish an earlier snapshot before planning the next one, so a
    /// plan never overruns the stroke queue.
    async fn drain(&mut self) {
        loop {
            let (frame, consumed) = match Frame::decode(&self.buffer) {
                Ok(parsed) => parsed,
                Err(DecodeError::Incomplete) => break,
                Err(_) => {
                    self.buffer.clear();
                    break;
                }
            };
            match frame {
                Frame::Text(text) => {
                    while !STROKES.is_empty() {
                        Timer::after_millis(5).await;
                    }
                    type_snapshot(&mut self.shadow, text);
                }
                Frame::Reset => self.shadow.clear(),
                Frame::ReleaseAll => release_all().await,
                // Ping and a version arriving on the wire are both no-ops.
                Frame::Ping | Frame::Version(_) => {}
                // One allowlisted key or chord, queued behind any plan already
                // typing; the USB task presses, holds, then releases it.
                Frame::Key { mods, scancode } => {
                    STROKES
                        .send(KeyboardCommand::Stroke(Stroke::Key { scancode, mods }))
                        .await;
                }
            }
            self.buffer.drain(..consumed);
        }
    }
}

/// Plans `text` against the `shadow` snapshot and queues the strokes. The
/// shadow advances only when the whole tail was typable.
fn type_snapshot(shadow: &mut heapless::String<MAX_TEXT_LEN>, text: &str) {
    let planned = plan(shadow, text, &UsEnglish, |stroke| {
        let _ = STROKES.try_send(KeyboardCommand::Stroke(stroke));
    });
    if planned.is_ok() {
        shadow.clear();
        let _ = shadow.push_str(text);
    }
}

/// Queues a release-all. Awaiting room (rather than `try_send`) matters: a
/// full queue is exactly when a safety release must not be dropped, and the
/// USB task always drains it.
async fn release_all() {
    STROKES.send(KeyboardCommand::ReleaseAll).await;
}

#[gatt_server]
struct Server {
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
}

/// The bonded-only write gate. Trouble has no permission level that means
/// "bonded": `EncryptionRequired` is satisfied by unauthenticated Just Works,
/// so the bond check is ours.
fn authorized(conn: &GattConnection<'_, '_, DefaultPacketPool>) -> bool {
    let raw = conn.raw();
    raw.is_bonded_peer() && raw.security_level().is_ok_and(|level| level.encrypted())
}

/// Returns a clone of the stored bond, for re-adding it to the stack.
fn load_bond() -> Option<BondInformation> {
    BOND.lock(|slot| slot.borrow().clone())
}

/// Whether a bond is stored, without cloning its keys out of the cell.
fn has_bond() -> bool {
    BOND.lock(|slot| slot.borrow().is_some())
}

fn store_bond(bond: BondInformation) {
    BOND.lock(|slot| *slot.borrow_mut() = Some(bond));
}

fn take_bond() -> Option<BondInformation> {
    BOND.lock(|slot| slot.borrow_mut().take())
}

/// Waits until the control runner has run and seeded the security RNG.
///
/// The control runner seeds the RNG from `LeRand` (`host.rs:1733`) and only
/// then sets `HostState::initialized` (`host.rs:1902`); every
/// `BleHost::command` (`host.rs:641`) awaits that latch before touching the
/// controller. Clearing the (empty) filter accept list is therefore a public
/// round trip that cannot complete before the seed exists. `advertise` waits
/// on the same latch for its first HCI command, so this only makes the
/// guarantee explicit and local to the advertising loop.
async fn wait_for_seeded<C: Controller>(peripheral: &mut Peripheral<'_, C, DefaultPacketPool>) {
    while peripheral.set_filter_accept_list(&[]).await.is_err() {
        Timer::after_millis(RETRY_MS).await;
    }
}

/// Samples SW1 and drives the blue LED on while the pairing window is open.
///
/// A press publishes the window (the live connection's `pairing_window` polls
/// the same pin), turns the LED on, and after `LONG_PRESS_MS` forgets the
/// stored bond once — from RAM and flash, confirmed by three green blinks —
/// but only a bond that was already present when the press began. A fresh
/// pairing happens while the button is held to open the window, and that
/// press must not forget the bond it just created. A release turns the LED
/// off and a fresh press re-arms the long-press timer.
async fn button_task<C: Controller>(
    button: &Input<'static>,
    mut blue: Output<'static>,
    mut green: Output<'static>,
    stack: &Stack<'_, C, DefaultPacketPool>,
    store: &BondStore,
) -> ! {
    let mut held = false;
    let mut held_ms = 0u64;
    let mut forgotten = false;
    let mut bond_at_press = false;
    loop {
        let low = button.is_low();
        if low {
            held_ms = held_ms.saturating_add(BUTTON_POLL_MS);
        } else {
            held_ms = 0;
            forgotten = false;
        }
        if low != held {
            held = low;
            if low {
                bond_at_press = has_bond();
            }
            // Active low: drive the pin low to light the LED.
            blue.set_level(if low { Level::Low } else { Level::High });
        }
        if low && !forgotten && bond_at_press && held_ms >= LONG_PRESS_MS {
            forgotten = true;
            if let Some(bond) = take_bond() {
                let _ = stack.remove_bond_information(bond.identity);
                store.clear().await;
                confirm_clear(&mut green).await;
            }
        }
        Timer::after_millis(BUTTON_POLL_MS).await;
    }
}

/// Three quick blinks on LD1 green: the long press erased the bond. LD1 is
/// deliberately not the window LED (LD2 blue, `P0.12`), so the two signals
/// cannot be confused.
async fn confirm_clear(green: &mut Output<'static>) {
    for _ in 0..3 {
        green.set_level(Level::Low);
        Timer::after_millis(BLINK_MS).await;
        green.set_level(Level::High);
        Timer::after_millis(BLINK_MS).await;
    }
}

/// Applies one pairing-window state to the live connection.
fn set_window(conn: &GattConnection<'_, '_, DefaultPacketPool>, open: bool) {
    if conn.raw().set_bondable(open).is_err() {
        // The connection is already gone; `select` drops this task next.
        return;
    }
    if open {
        // Ask the central to pair now that we are bondable. Errors when the
        // link is already encrypted, which is fine.
        let _ = conn.raw().request_security();
    }
}

/// Keeps the connection's pairing window in step with SW1 for as long as the
/// connection lives. Dropped by `select` when `gatt_events_task` ends.
async fn pairing_window(conn: &GattConnection<'_, '_, DefaultPacketPool>, button: &Input<'static>) {
    let mut open = button.is_low();
    set_window(conn, open);
    loop {
        Timer::after_millis(BUTTON_POLL_MS).await;
        let low = button.is_low();
        if low != open {
            open = low;
            set_window(conn, open);
        }
    }
}

/// Advertises the gate's name and service UUID, then waits for a central to
/// connect. The name goes in the scan response because a 128-bit UUID plus the
/// flags already spend most of the 31-byte advertisement payload.
async fn advertise<'values, 'server, C: Controller>(
    peripheral: &mut Peripheral<'values, C, DefaultPacketPool>,
    server: &'server Server<'values>,
) -> Result<GattConnection<'values, 'server, DefaultPacketPool>, BleHostError<C::Error>> {
    let mut adv_data = [0; 31];
    let adv_len = AdStructure::encode_slice(
        &[
            AdStructure::Flags(LE_GENERAL_DISCOVERABLE | BR_EDR_NOT_SUPPORTED),
            AdStructure::CompleteServiceUuids128(&[proto::SERVICE_UUID.to_le_bytes()]),
        ],
        &mut adv_data[..],
    )?;
    let mut scan_data = [0; 31];
    let scan_len = AdStructure::encode_slice(
        &[AdStructure::CompleteLocalName(b"blustroke")],
        &mut scan_data[..],
    )?;

    let advertiser = peripheral
        .advertise(
            &Default::default(),
            Advertisement::ConnectableScannableUndirected {
                adv_data: &adv_data[..adv_len],
                scan_data: &scan_data[..scan_len],
            },
        )
        .await?;
    let conn = advertiser.accept().await?.with_attribute_server(server)?;
    Ok(conn)
}

/// Handles each connection's GATT events until it disconnects.
async fn gatt_events_task(
    server: &Server<'_>,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    frames: &mut FrameReceiver,
    store: &BondStore,
) -> Result<(), Error> {
    let rx_handle = server.proto.rx.handle;
    loop {
        match conn.next().await {
            GattConnectionEvent::Disconnected { .. } => {
                // The safety net: whatever the peer left queued is followed by
                // a release, so a dropped link cannot hold a key down.
                release_all().await;
                return Ok(());
            }
            // Never log the bond; only its presence matters here. Persist
            // before publishing it, so a reset right after a pairing still
            // finds it on flash.
            GattConnectionEvent::PairingComplete {
                bond: Some(bond), ..
            } => {
                store.save(&bond).await;
                store_bond(bond);
            }
            GattConnectionEvent::PairingComplete { bond: None, .. } => {}
            GattConnectionEvent::Gatt { event } => {
                let reply = match event {
                    GattEvent::Write(event) if event.handle() == rx_handle => {
                        if !authorized(conn) {
                            conn.raw().disconnect();
                            event.reject(AttErrorCode::INSUFFICIENT_AUTHENTICATION)
                        } else {
                            let appended = event.with_data(|_offset, data| frames.append(data));
                            if appended {
                                frames.drain().await;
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
            _ => {}
        }
    }
}

/// Drives the host stack's runner forever, retrying on a non-fatal error.
async fn run_host<C: Controller>(mut runner: Runner<'_, C, DefaultPacketPool>) -> ! {
    loop {
        if runner.run().await.is_err() {
            Timer::after_millis(RETRY_MS).await;
        }
    }
}

/// Advertise, serve, re-advertise forever.
async fn run_gatt<'p, C: Controller>(
    stack: &Stack<'_, C, DefaultPacketPool>,
    server: &Server<'p>,
    peripheral: &mut Peripheral<'p, C, DefaultPacketPool>,
    button: &Input<'static>,
    store: &BondStore,
) -> ! {
    wait_for_seeded(peripheral).await;
    let mut frames = FrameReceiver::new();
    loop {
        if let Some(bond) = load_bond() {
            let _ = stack.add_bond_information(bond);
        }
        match advertise(peripheral, server).await {
            Ok(conn) => {
                // A stored bond means the peer should resume encryption on
                // reconnect: ask for security even with the window closed, so
                // a returning peer reaches `authorized` without the button.
                // `bondable` stays false, so this cannot create a new bond.
                if load_bond().is_some() {
                    let _ = conn.raw().request_security();
                }
                let _ = select(
                    gatt_events_task(server, &conn, &mut frames, store),
                    pairing_window(&conn, button),
                )
                .await;
                let _ = conn.raw().set_bondable(false);
            }
            Err(_) => Timer::after_millis(RETRY_MS).await,
        }
    }
}

/// Runs the whole BLE half: the host runner, the advertising/GATT loop and the
/// SW1 pairing window. Only a panic can end it.
pub(crate) async fn run<C: Controller>(
    stack: &Stack<'_, C, DefaultPacketPool>,
    peripheral: &mut Peripheral<'_, C, DefaultPacketPool>,
    runner: Runner<'_, C, DefaultPacketPool>,
    controls: Controls,
    store: &BondStore,
) -> ! {
    // Seed the in-RAM bond from flash before the first advertisement: trouble
    // only resumes encryption for a peer it already knows.
    if let Some(bond) = store.restore().await {
        store_bond(bond);
    }

    let server = Server::new_with_config(GapConfig::Peripheral(PeripheralConfig {
        name: "blustroke",
        appearance: &appearance::human_interface_device::KEYBOARD,
    }))
    .expect("the GAP configuration is valid");
    let Controls {
        button,
        blue,
        green,
    } = controls;

    join(
        button_task(&button, blue, green, stack, store),
        join(
            run_host(runner),
            run_gatt(stack, &server, peripheral, &button, store),
        ),
    )
    .await;
    unreachable!("the BLE tasks never return")
}
