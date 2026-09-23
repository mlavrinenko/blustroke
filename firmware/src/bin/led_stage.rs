//! Stage-marker image: the same BLE half as `ble_only.rs`, with the PCA10059
//! RGB LED reporting progress so a crash can be located without a debugger.
//!
//! Active-low LEDs on P0.6 (green), P0.8 (red) and P0.12 (blue).
//!
//! Observed pattern -> last thing that worked:
//! - three green busy-wait blinks   -> the app runs at 0x1000 without interrupts
//! - then three blue timer blinks   -> RTC1 interrupts arrive
//! - then green steady + blue steady (cyan) -> stuck in the RTC1 await if the
//!   blue never blinked; otherwise stuck inside MPSL init
//! - green + blue steady            -> MPSL init done; dies in SDC build
//! - green + blue + red steady      -> SDC done; dies in the trouble stack
//! - all three blinking (white)     -> BLE stack running and advertising

#![no_std]
#![no_main]

use embassy_executor::Spawner;

use firmware::bisect::{self, Mode};

#[embassy_executor::main]
async fn main(spawner: Spawner) {
    // `cortex-m-rt` never relocates the vector table, and this bootloader does
    // not do it for the application either, so every interrupt would vector
    // through the MBR at 0x0. Point VTOR at our table and clear PRIMASK.
    unsafe {
        core::ptr::write_volatile(0xE000_ED08 as *mut u32, 0x1000);
        cortex_m::interrupt::enable();
    }

    let p = embassy_nrf::init(Default::default());
    bisect::run(spawner, p, Mode::Stage).await;
}
