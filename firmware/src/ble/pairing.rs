//! The pairing window and the in-RAM bond: SW1 sampling, advertising, and the
//! security handshake that opens bonding on a live connection.

use core::cell::RefCell;

use embassy_futures::select::{Either, select};
use embassy_nrf::gpio::{Input, Level, Output};
use embassy_sync::blocking_mutex::Mutex;
use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_time::{Instant, Timer};
use trouble_host::prelude::*;

use crate::led::{self, Green};
use crate::store::BondStore;

use super::gatt::Server;
use super::{BUTTON_POLL_MS, LONG_PRESS_MS, RETRY_MS};

/// The single in-RAM bond. Trouble's security manager keeps its own copy
/// inside `HostResources`; this one is the app's, so it can be dropped on a
/// long press and re-added before advertising. Never log it: its
/// `Debug`/defmt implementations render the raw LTK.
static BOND: Mutex<CriticalSectionRawMutex, RefCell<Option<BondInformation>>> =
    Mutex::new(RefCell::new(None));

/// Returns a clone of the stored bond, for re-adding it to the stack.
pub(super) fn load_bond() -> Option<BondInformation> {
    BOND.lock(|slot| slot.borrow().clone())
}

/// Whether a bond is stored, without cloning its keys out of the cell.
fn has_bond() -> bool {
    BOND.lock(|slot| slot.borrow().is_some())
}

pub(super) fn store_bond(bond: BondInformation) {
    BOND.lock(|slot| *slot.borrow_mut() = Some(bond));
}

fn take_bond() -> Option<BondInformation> {
    BOND.lock(|slot| slot.borrow_mut().take())
}

/// Clears the stored bond everywhere: trouble's copy on the stack, this
/// module's in-RAM copy, and the flash pages, then confirms with three green
/// blinks. Shared by the SW1 long press and the `clear-bond` frame, so the two
/// paths cannot diverge. A frame only reaches it through the bonded-and-
/// encrypted write gate in [`super::gatt`]. `take_bond` makes it idempotent:
/// a second request finds nothing and is a no-op.
pub(super) async fn clear_bond<C: Controller>(
    stack: &Stack<'_, C, DefaultPacketPool>,
    store: &BondStore,
    green: &'static Green,
) {
    if let Some(bond) = take_bond() {
        let _ = stack.remove_bond_information(bond.identity);
        store.clear().await;
        led::confirm_clear(green).await;
    }
}

/// How long the seed handshake may fail before the red pattern starts. A
/// healthy boot takes milliseconds, so this only speaks for a stalled runner.
const SEED_STUCK_MS: u64 = 12_000;

/// Waits until the control runner has run and seeded the security RNG, showing
/// a slow red pattern if the seed is still missing after [`SEED_STUCK_MS`].
///
/// The control runner seeds the RNG from `LeRand` (`host.rs:1733`) and only
/// then sets `HostState::initialized` (`host.rs:1902`); every
/// `BleHost::command` (`host.rs:641`) awaits that latch before touching the
/// controller. Clearing the (empty) filter accept list is therefore a public
/// round trip that cannot complete before the seed exists. `advertise` waits
/// on the same latch for its first HCI command, so this only makes the
/// guarantee explicit and local to the advertising loop.
///
/// The probe is bounded on its own: a stalled runner leaves the command
/// waiting on the latch before any controller traffic, so dropping that wait
/// is safe, and each timeout retries rather than hanging silently.
pub(super) async fn wait_for_seeded<C: Controller>(
    peripheral: &mut Peripheral<'_, C, DefaultPacketPool>,
    red: &mut Output<'static>,
) {
    let start = Instant::now();
    loop {
        match select(
            peripheral.set_filter_accept_list(&[]),
            Timer::after_millis(RETRY_MS),
        )
        .await
        {
            Either::First(Ok(())) => return,
            Either::First(Err(_)) | Either::Second(()) => {}
        }
        if start.elapsed().as_millis() >= SEED_STUCK_MS {
            led::stuck_seed(red).await;
        }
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
pub(super) async fn button_task<C: Controller>(
    button: &Input<'static>,
    mut blue: Output<'static>,
    green: &'static Green,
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
            clear_bond(stack, store, green).await;
        }
        Timer::after_millis(BUTTON_POLL_MS).await;
    }
}

/// Applies one pairing-window state to the live connection.
///
/// Only `bondable` changes: the central discovers the dongle and initiates
/// the bond itself, and calling `request_security` here as well would send a
/// second security request (the connect path already asks for a stored bond),
/// which Android shows as two pairing dialogs.
fn set_window(conn: &GattConnection<'_, '_, DefaultPacketPool>, open: bool) {
    if conn.raw().set_bondable(open).is_err() {
        // The connection is already gone; `select` drops this task next.
    }
}

/// Keeps the connection's pairing window in step with SW1 for as long as the
/// connection lives. Dropped by `select` when `gatt_events_task` ends.
pub(super) async fn pairing_window(
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    button: &Input<'static>,
) {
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
pub(super) async fn advertise<'values, 'server, C: Controller>(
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
