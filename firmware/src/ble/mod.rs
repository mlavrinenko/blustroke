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

use embassy_futures::join::join;
use embassy_futures::select::select;
use embassy_nrf::gpio::{Input, Output};
use embassy_time::Timer;
use trouble_host::prelude::*;

use crate::store::BondStore;

use frames::FrameReceiver;
use gatt::{Server, gatt_events_task};
use pairing::{advertise, button_task, load_bond, pairing_window, store_bond, wait_for_seeded};

mod frames;
mod gatt;
mod pairing;

pub(crate) use frames::{KeyboardCommand, KeyboardReceiver, keyboard_receiver};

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
