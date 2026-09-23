//! Bisect image: the phase-1 gate's BLE half with every USB path removed, so a
//! single flash can tell whether MPSL + SDC + trouble advertise at `0x1000`
//! (this image stays up) or the crash is in MPSL/SDC itself (nothing appears).
//!
//! Same MPSL clock config, peripherals, SDC feature set and GATT service as
//! `main.rs`; the differences are that no USB driver is created, no bond store
//! exists, and the GATT loop accepts every event instead of gating writes on a
//! bond.

#![no_std]
#![no_main]

use embassy_executor::Spawner;

use firmware::bisect::{self, Mode};

#[embassy_executor::main]
async fn main(spawner: Spawner) {
    let p = embassy_nrf::init(Default::default());
    bisect::run(spawner, p, Mode::Plain).await;
}
