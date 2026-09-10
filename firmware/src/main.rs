//! Phase-0 firmware shell: prove the cross toolchain, `memory.x`, and the
//! link step work before any radio or USB code exists. The only behaviour is
//! the reset handler spinning forever.

#![no_std]
#![no_main]

use core::panic::PanicInfo;

/// Reset handler installed by `cortex-m-rt`. Reaching it means the bootloader
/// jumped to a valid image; nothing else is wired up yet.
#[cortex_m_rt::entry]
fn main() -> ! {
    idle()
}

#[panic_handler]
fn panic(_info: &PanicInfo) -> ! {
    idle()
}

/// Do nothing forever without busy-waiting the core to full power.
fn idle() -> ! {
    loop {
        core::hint::spin_loop();
    }
}
