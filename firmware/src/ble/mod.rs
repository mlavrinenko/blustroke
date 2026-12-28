//! The BLE half of the gate: a trouble-host peripheral that advertises the
//! proto service and accepts frames only over a bonded, encrypted link, plus
//! the SW1-gated pairing state machine that makes bonding possible.

use embassy_futures::join::join;
use embassy_nrf::gpio::{Input, Output};
use embassy_time::Timer;
use trouble_host::prelude::*;

use crate::led::{self, Leds};
use crate::store::BondStore;

use frames::FrameReceiver;
use gatt::{BondClear, gatt_events_task};
use pairing::{button_task, load_bond, store_bond, wait_for_controller};

pub(crate) use gatt::Server;
pub(crate) use pairing::advertise;

mod frames;
mod gatt;
mod pairing;

pub use frames::{KeyboardCommand, KeyboardReceiver, keyboard_receiver};

/// How often SW1 is sampled; also the debounce quantum for the window and the
/// long-press timer.
const BUTTON_POLL_MS: u64 = 20;

/// A press at least this long forgets the current bond, in RAM and on flash.
const LONG_PRESS_MS: u64 = 3_000;

const RETRY_MS: u64 = 500;

/// The board pins the BLE half drives: SW1, the pairing-window LED and the
/// shared status LEDs. One struct keeps [`run`] under the too-many-arguments
/// lint and names each role once.
pub struct Controls {
    /// SW1 (`P1.06`), active low with an internal pull-up.
    pub button: Input<'static>,
    pub blue: Output<'static>,
    pub leds: Leds,
}

/// Drives the host stack's runner forever, retrying on a non-fatal error.
async fn run_host<C: Controller>(mut runner: Runner<'_, C, DefaultPacketPool>) -> ! {
    loop {
        if runner.run().await.is_err() {
            Timer::after_millis(RETRY_MS).await;
        }
    }
}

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
    wait_for_controller(peripheral, &mut leds.red).await;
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
                if load_bond().is_some() && conn.raw().is_bonded_peer() {
                    let _ = conn.raw().request_security();
                }
                let _ = gatt_events_task(&server, &conn, &mut frames, &bonds, button).await;
                let _ = conn.raw().set_bondable(false);
            }
            Err(_) => Timer::after_millis(RETRY_MS).await,
        }
    }
}

pub async fn run<C: Controller>(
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
