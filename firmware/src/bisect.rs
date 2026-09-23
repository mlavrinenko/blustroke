//! The shared body of the diagnostic bisect images: the gate's radio path
//! without USB, the bond store or the security model.
//!
//! `bin/ble_only.rs` and `bin/led_stage.rs` are thin entry points over [`run`].
//! `Mode::Stage` adds the LED ladder that locates a stall without a debugger;
//! `Mode::Plain` is the USB-less bisect that only asks whether MPSL + SDC +
//! trouble advertise at `0x1000`.

use embassy_executor::Spawner;
use embassy_futures::join::join;
use embassy_nrf::Peripherals;
use embassy_nrf::gpio::{Level, Output, OutputDrive};
use embassy_time::Timer;
use nrf_sdc as sdc;
use trouble_host::prelude::*;

use crate::ble::{Server, advertise};
use crate::bringup;

/// Which diagnostic image is running.
pub enum Mode {
    /// No LEDs: prove the radio comes up, nothing else.
    Plain,
    /// Drive the RGB LED through each bring-up stage, then blink a heartbeat
    /// once the stack is advertising.
    Stage,
}

/// The stage ladder's three channels.
struct Ladder {
    green: Output<'static>,
    red: Output<'static>,
    blue: Output<'static>,
}

/// Drives the host stack's runner forever, retrying on a non-fatal error.
async fn run_host<C: Controller>(mut runner: Runner<'_, C, DefaultPacketPool>) -> ! {
    loop {
        if runner.run().await.is_err() {
            Timer::after_millis(200).await;
        }
    }
}

/// Advertise, serve, re-advertise forever.
async fn run_gatt<'values, C: Controller>(
    server: &Server<'values>,
    peripheral: &mut Peripheral<'values, C, DefaultPacketPool>,
) -> ! {
    loop {
        match advertise(peripheral, server).await {
            Ok(conn) => {
                let _ = gatt_events_task(&conn).await;
            }
            Err(_) => Timer::after_millis(500).await,
        }
    }
}

/// Accepts every GATT event, including writes; the bisect only needs the link
/// to exist, not the frame plumbing.
async fn gatt_events_task(conn: &GattConnection<'_, '_, DefaultPacketPool>) -> Result<(), Error> {
    loop {
        match conn.next().await {
            GattConnectionEvent::Disconnected { .. } => return Ok(()),
            GattConnectionEvent::Gatt { event } => {
                if let Ok(reply) = event.accept() {
                    let _ = reply.send().await;
                }
            }
            _ => {}
        }
    }
}

/// Blinks all three LEDs together: the stack is up.
async fn heartbeat(ladder: &mut Ladder) -> ! {
    loop {
        ladder.green.set_high();
        ladder.red.set_high();
        ladder.blue.set_high();
        Timer::after_millis(300).await;
        ladder.green.set_low();
        ladder.red.set_low();
        ladder.blue.set_low();
        Timer::after_millis(300).await;
    }
}

/// Runs one bisect image: radio bring-up, then advertising forever.
pub async fn run(spawner: Spawner, p: Peripherals, mode: Mode) {
    let (board, radio) = bringup::split(p);

    let mut ladder = match mode {
        Mode::Plain => None,
        Mode::Stage => Some(Ladder {
            green: Output::new(board.green, Level::High, OutputDrive::Standard),
            red: Output::new(board.red, Level::High, OutputDrive::Standard),
            blue: Output::new(board.blue, Level::High, OutputDrive::Standard),
        }),
    };

    if let Some(ladder) = ladder.as_mut() {
        // Stage 0: prove the app runs at 0x1000 at all, with no interrupts:
        // three green blinks driven by a busy loop.
        for _ in 0..3 {
            ladder.green.set_low();
            cortex_m::asm::delay(12_800_000);
            ladder.green.set_high();
            cortex_m::asm::delay(12_800_000);
        }
        ladder.green.set_low();

        // Stage 0b: do timer interrupts arrive at all? Three blue blinks
        // through the embassy time driver (RTC1). If the blue never blinks,
        // interrupts are dead and every later await would hang too.
        for _ in 0..3 {
            ladder.blue.set_low();
            Timer::after_millis(200).await;
            ladder.blue.set_high();
            Timer::after_millis(200).await;
        }
    }

    // Stage 1: MPSL init. Blue on when it survives (green stays on).
    let mpsl = bringup::mpsl_plain(spawner, radio.mpsl);
    if let Some(ladder) = ladder.as_mut() {
        ladder.blue.set_low();
    }

    // Stage 2: SDC build. Red on when it survives.
    let mut rng = bringup::rng(radio.rng);
    let mut mem = sdc::Mem::<4696>::new();
    let sdc = bringup::build_sdc(radio.sdc, &mut rng, mpsl, &mut mem)
        .expect("SDC supports advertising and one peripheral link");
    if let Some(ladder) = ladder.as_mut() {
        ladder.red.set_low();
    }

    // Stage 3: the trouble stack and the advertise loop. Heartbeat when up.
    let mut resources: HostResources<DefaultPacketPool, 1, 2> = HostResources::new();
    let stack = bringup::stack(sdc, &mut resources);
    let mut peripheral = stack.peripheral();
    let runner = stack.runner();
    let server = Server::new_with_config(GapConfig::Peripheral(PeripheralConfig {
        name: "blustroke",
        appearance: &appearance::human_interface_device::KEYBOARD,
    }))
    .expect("the GAP configuration is valid");

    let serve = async { join(run_host(runner), run_gatt(&server, &mut peripheral)).await };
    match ladder.as_mut() {
        Some(ladder) => {
            join(serve, heartbeat(ladder)).await;
        }
        None => {
            serve.await;
        }
    }
}
