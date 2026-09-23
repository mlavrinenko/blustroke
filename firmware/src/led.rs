//! The status LEDs and their patterns.
//!
//! LD1 green (`P0.06`) marks the boot: a short, fast blip once the radio is
//! seeded and about to advertise, and — behind `stage-blink` — the numbered
//! stage marks. The first of those, stage 0, is a fast busy-waited double
//! pulse: it needs no timer, so if only it blinks the time driver is dead.
//! The marks after it are timer-driven and slow. LD2 blue (`P0.12`) is the
//! pairing window and stays with `button_task`. The red channel (`P0.08`) is
//! unused in production and pulses slowly whenever the seed wait is overdue,
//! or as ladder marks behind the feature.
//!
//! Green has two users: `button_task` plays the clear confirmation and the
//! GATT loop raises the seed blip, so both drive it through the [`Green`]
//! mutex. Every lock covers a single `set_level`; no lock is ever held across
//! a `Timer::after`, so neither task can stall the other.
//!
//! Every blink timing lives in [`timing`], selected at compile time:
//! `stage-blink` stretches the pulses and gaps so the counts can be read.

use core::cell::RefCell;

use embassy_nrf::gpio::{Level, Output};
use embassy_sync::blocking_mutex::Mutex;
use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_time::Timer;
use static_cell::StaticCell;

/// LD1 green (`P0.06`), active low, shared by the boot indication and the
/// clear confirmation. The `RefCell` is the safe mutable access the blocking
/// mutex documents: each borrow covers one `set_level` and nothing awaits
/// while it is held.
pub type Green = Mutex<CriticalSectionRawMutex, RefCell<Output<'static>>>;

/// Takes ownership of the green pin in the one cell both of its users borrow.
/// Called once, before either user exists.
pub fn green(output: Output<'static>) -> &'static Green {
    static GREEN: StaticCell<Green> = StaticCell::new();
    GREEN.init(Green::new(RefCell::new(output)))
}

/// The LED pins the boot path and the BLE half drive.
pub struct Leds {
    /// Green (`P0.06`), the boot indication and the clear confirmation.
    pub green: &'static Green,
    /// Red (`P0.08`), the seed-wait warning and the ladder's red 1-2.
    pub red: Output<'static>,
}

/// Every blink timing in one place, chosen at compile time.
mod timing {
    /// Production boot blip: a fast green double-pulse at the seed, tens of
    /// milliseconds on and off.
    #[cfg(not(feature = "stage-blink"))]
    pub(super) const BLIP_ON_MS: u64 = 40;
    #[cfg(not(feature = "stage-blink"))]
    pub(super) const BLIP_OFF_MS: u64 = 60;

    /// Clear confirmation: three quick green blinks.
    pub(super) const CONFIRM_ON_MS: u64 = 100;
    pub(super) const CONFIRM_OFF_MS: u64 = 100;

    /// Seed-wait warning: slow red pulses, repeated until the seed arrives.
    pub(super) const STUCK_ON_MS: u64 = 300;
    pub(super) const STUCK_OFF_MS: u64 = 300;
    pub(super) const STUCK_PULSES: u8 = 3;

    /// Stage ladder: longer pulses and a group gap big enough to count by.
    #[cfg(feature = "stage-blink")]
    pub(super) const STAGE_ON_MS: u64 = 150;
    #[cfg(feature = "stage-blink")]
    pub(super) const STAGE_OFF_MS: u64 = 250;
    /// Stage 0's busy-waited pulse: faster than the numbered marks, so a
    /// glance cannot read it as green 1 or 2.
    #[cfg(feature = "stage-blink")]
    pub(super) const STAGE_ZERO_ON_MS: u32 = 40;
    #[cfg(feature = "stage-blink")]
    pub(super) const STAGE_ZERO_OFF_MS: u32 = 60;
    #[cfg(feature = "stage-blink")]
    pub(super) const STAGE_GROUP_GAP_MS: u64 = 1_200;

    /// The nRF52840 core runs at 64 MHz once `embassy_nrf::init` has taken the
    /// high-frequency clock; stage 0's busy wait counts in cycles.
    #[cfg(feature = "stage-blink")]
    pub(super) const CORE_CYCLES_PER_MS: u32 = 64_000;
}

fn set(green: &Green, level: Level) {
    green.lock(|led| led.borrow_mut().set_level(level));
}

/// The production boot indication: a short, fast green blip at the moment the
/// radio is seeded and about to advertise.
#[cfg(not(feature = "stage-blink"))]
pub(crate) async fn boot_blip(green: &Green) {
    for _ in 0..2 {
        set(green, Level::Low);
        Timer::after_millis(timing::BLIP_ON_MS).await;
        set(green, Level::High);
        Timer::after_millis(timing::BLIP_OFF_MS).await;
    }
}

/// Three quick green blinks: SW1's long press erased the bond.
pub(crate) async fn confirm_clear(green: &Green) {
    for _ in 0..3 {
        set(green, Level::Low);
        Timer::after_millis(timing::CONFIRM_ON_MS).await;
        set(green, Level::High);
        Timer::after_millis(timing::CONFIRM_OFF_MS).await;
    }
}

/// A slow red pattern shown while the seed handshake is overdue; the caller
/// keeps retrying afterwards.
pub(crate) async fn stuck_seed(red: &mut Output<'static>) {
    for _ in 0..timing::STUCK_PULSES {
        red.set_level(Level::Low);
        Timer::after_millis(timing::STUCK_ON_MS).await;
        red.set_level(Level::High);
        Timer::after_millis(timing::STUCK_OFF_MS).await;
    }
}

/// Stage 0: a fast green double-pulse waited out in a busy loop, so it shows
/// even when the time driver or its interrupts never come up. Its fast shape
/// keeps it from being read as the slow numbered green 1-5 (`stage-blink`
/// builds only).
#[cfg(feature = "stage-blink")]
pub fn stage_zero(green: &Green) {
    let on = timing::STAGE_ZERO_ON_MS * timing::CORE_CYCLES_PER_MS;
    let off = timing::STAGE_ZERO_OFF_MS * timing::CORE_CYCLES_PER_MS;
    for _ in 0..2 {
        set(green, Level::Low);
        cortex_m::asm::delay(on);
        set(green, Level::High);
        cortex_m::asm::delay(off);
    }
}

/// A numbered stage mark in green (`stage-blink` builds only).
#[cfg(feature = "stage-blink")]
pub async fn stage_green(green: &Green, count: u8) {
    for _ in 0..count {
        set(green, Level::Low);
        Timer::after_millis(timing::STAGE_ON_MS).await;
        set(green, Level::High);
        Timer::after_millis(timing::STAGE_OFF_MS).await;
    }
}

/// A numbered stage mark in red (`stage-blink` builds only).
#[cfg(feature = "stage-blink")]
pub(crate) async fn stage_red(red: &mut Output<'static>, count: u8) {
    for _ in 0..count {
        red.set_level(Level::Low);
        Timer::after_millis(timing::STAGE_ON_MS).await;
        red.set_level(Level::High);
        Timer::after_millis(timing::STAGE_OFF_MS).await;
    }
}

/// The longer pause that separates two stage groups (`stage-blink` only).
#[cfg(feature = "stage-blink")]
pub async fn stage_gap() {
    Timer::after_millis(timing::STAGE_GROUP_GAP_MS).await;
}
