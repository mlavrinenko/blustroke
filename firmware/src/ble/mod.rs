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

use crate::led::{self, Leds};
use crate::store::BondStore;

use frames::FrameReceiver;
use gatt::{BondClear, Server, gatt_events_task};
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

/// How long to wait before retrying advertising or the seed handshake.
const RETRY_MS: u64 = 500;

/// The board pins the BLE half drives: SW1, the pairing-window LED and the
/// shared status LEDs. One struct keeps [`run`] under the too-many-arguments
/// lint and names each role once.
pub(crate) struct Controls {
    /// SW1 (`P1.06`), active low with an internal pull-up.
    pub(crate) button: Input<'static>,
    /// LD2 blue (`P0.12`), the pairing-window indicator.
    pub(crate) blue: Output<'static>,
    /// The green boot/clear LED and the red seed-wait LED.
    pub(crate) leds: Leds,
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
async fn run_gatt<C: Controller>(
    stack: &Stack<'_, C, DefaultPacketPool>,
    peripheral: &mut Peripheral<'_, C, DefaultPacketPool>,
    button: &Input<'static>,
    leds: &mut Leds,
    store: &BondStore,
) -> ! {
    let server = Server::new_with_config(GapConfig::Peripheral(PeripheralConfig {
        name: "blustroke",
        appearance: &appearance::human_interface_device::KEYBOARD,
    }))
    .expect("the GAP configuration is valid");

    #[cfg(feature = "stage-blink")]
    {
        led::stage_red(&mut leds.red, 1).await;
        led::stage_gap().await;
    }
    wait_for_seeded(peripheral, &mut leds.red).await;
    #[cfg(feature = "stage-blink")]
    led::stage_red(&mut leds.red, 2).await;
    #[cfg(not(feature = "stage-blink"))]
    led::boot_blip(leds.green).await;
    let mut frames = FrameReceiver::new();
    let bonds = BondClear {
        stack,
        store,
        green: leds.green,
    };
    loop {
        if let Some(bond) = load_bond() {
            let _ = stack.add_bond_information(bond);
        }
        match advertise(peripheral, &server).await {
            Ok(conn) => {
                // A stored bond means the peer should resume encryption on
                // reconnect: ask for security even with the window closed, so
                // a returning peer reaches `authorized` without the button.
                // `bondable` stays false, so this cannot create a new bond.
                // With SW1 held, `pairing_window` below opens the window and
                // asks itself; asking here too sends a second security request
                // and Android shows two pairing dialogs.
                if load_bond().is_some() && !button.is_low() {
                    let _ = conn.raw().request_security();
                }
                let _ = select(
                    gatt_events_task(&server, &conn, &mut frames, &bonds),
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
    let Controls {
        button,
        blue,
        mut leds,
    } = controls;

    // Seed the in-RAM bond from flash before the first advertisement: trouble
    // only resumes encryption for a peer it already knows.
    #[cfg(feature = "stage-blink")]
    led::stage_green(leds.green, 4).await;
    if let Some(bond) = store.restore().await {
        store_bond(bond);
    }
    #[cfg(feature = "stage-blink")]
    {
        led::stage_green(leds.green, 5).await;
        led::stage_gap().await;
    }

    let green = leds.green;

    join(
        button_task(&button, blue, green, stack, store),
        join(
            run_host(runner),
            run_gatt(stack, peripheral, &button, &mut leds, store),
        ),
    )
    .await;
    unreachable!("the BLE tasks never return")
}
