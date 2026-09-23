//! Radio bring-up shared by the gate image and the diagnostic bisect images:
//! the interrupt bindings, MPSL, the SoftDevice Controller, the trouble host
//! stack and the fault handlers every image needs.
//!
//! The images differ only in the details this module parameterizes: the gate
//! image takes MPSL `with_timeslots` (the bond store writes flash in a
//! timeslot) and drives USB, while the bisect images take plain MPSL and stop
//! at advertising. `USBD` is bound for the gate image's driver; the bisect
//! images never construct one, so their binding is inert.

use bt_hci::param::BdAddr;
use embassy_executor::Spawner;
use embassy_nrf::mode::Async;
use embassy_nrf::{Peri, bind_interrupts, pac, peripherals, rng, usb};
use nrf_mpsl::MultiprotocolServiceLayer;
use nrf_sdc::{self as sdc, mpsl};
use static_cell::StaticCell;
use trouble_host::prelude::*;

// The radio interrupt handlers, plus `USBD` for the gate image's USB driver.
bind_interrupts!(pub struct Irqs {
    RNG => rng::InterruptHandler<peripherals::RNG>;
    EGU0_SWI0 => nrf_sdc::mpsl::LowPrioInterruptHandler;
    CLOCK_POWER => nrf_sdc::mpsl::ClockInterruptHandler;
    RADIO => nrf_sdc::mpsl::HighPrioInterruptHandler;
    TIMER0 => nrf_sdc::mpsl::HighPrioInterruptHandler;
    RTC0 => nrf_sdc::mpsl::HighPrioInterruptHandler;
    USBD => usb::InterruptHandler<peripherals::USBD>;
});

/// How many outgoing L2CAP buffers per link.
const L2CAP_TXQ: u8 = 3;
/// How many incoming L2CAP buffers per link.
const L2CAP_RXQ: u8 = 3;
/// Size of L2CAP packets: enough for one 251-byte data PDU.
const L2CAP_MTU: u16 = 251;

/// The pins the images drive directly: the RGB status LEDs, SW1 and the two
/// peripherals the gate image's USB and bond store take.
pub struct Board {
    pub green: Peri<'static, peripherals::P0_06>,
    pub red: Peri<'static, peripherals::P0_08>,
    pub blue: Peri<'static, peripherals::P0_12>,
    pub button: Peri<'static, peripherals::P1_06>,
    pub usbd: Peri<'static, peripherals::USBD>,
    pub nvmc: Peri<'static, peripherals::NVMC>,
}

/// The peripherals MPSL and the SDC take, pre-built so every image agrees on
/// which PPI channels the radio owns.
pub struct Radio {
    pub mpsl: mpsl::Peripherals<'static>,
    pub sdc: sdc::Peripherals<'static>,
    pub rng: Peri<'static, peripherals::RNG>,
}

/// Splits `embassy_nrf::init`'s peripherals into the board pins and the radio
/// parts.
pub fn split(p: embassy_nrf::Peripherals) -> (Board, Radio) {
    let board = Board {
        green: p.P0_06,
        red: p.P0_08,
        blue: p.P0_12,
        button: p.P1_06,
        usbd: p.USBD,
        nvmc: p.NVMC,
    };
    let radio = Radio {
        mpsl: mpsl::Peripherals::new(p.RTC0, p.TIMER0, p.TEMP, p.PPI_CH19, p.PPI_CH30, p.PPI_CH31),
        sdc: sdc::Peripherals::new(
            p.PPI_CH17, p.PPI_CH18, p.PPI_CH20, p.PPI_CH21, p.PPI_CH22, p.PPI_CH23, p.PPI_CH24,
            p.PPI_CH25, p.PPI_CH26, p.PPI_CH27, p.PPI_CH28, p.PPI_CH29,
        ),
        rng: p.RNG,
    };
    (board, radio)
}

/// The MPSL needs its own task because `mpsl_run` is a driver loop the radio
/// interrupt hands work to.
#[embassy_executor::task]
pub async fn mpsl_task(mpsl: &'static MultiprotocolServiceLayer<'static>) -> ! {
    mpsl.run().await
}

/// The low-frequency clock configuration every image uses.
pub fn lfclk_config() -> mpsl::raw::mpsl_clock_lfclk_cfg_t {
    mpsl::raw::mpsl_clock_lfclk_cfg_t {
        source: mpsl::raw::MPSL_CLOCK_LF_SRC_RC as u8,
        rc_ctiv: mpsl::raw::MPSL_RECOMMENDED_RC_CTIV as u8,
        rc_temp_ctiv: mpsl::raw::MPSL_RECOMMENDED_RC_TEMP_CTIV as u8,
        accuracy_ppm: mpsl::raw::MPSL_DEFAULT_CLOCK_ACCURACY_PPM as u16,
        skip_wait_lfclk_started: mpsl::raw::MPSL_DEFAULT_SKIP_WAIT_LFCLK_STARTED != 0,
    }
}

/// Initializes MPSL without timeslot support and starts its task. The bisect
/// images use this: they have no bond store and write no flash.
pub fn mpsl_plain(
    spawner: Spawner,
    p: mpsl::Peripherals<'static>,
) -> &'static MultiprotocolServiceLayer<'static> {
    static MPSL: StaticCell<MultiprotocolServiceLayer> = StaticCell::new();
    let mpsl = MPSL.init(
        mpsl::MultiprotocolServiceLayer::new(p, Irqs, lfclk_config())
            .expect("MPSL clock configuration is valid"),
    );
    spawn(spawner, mpsl);
    mpsl
}

/// Initializes MPSL with one timeslot session and starts its task. The gate
/// image uses this: bond-store flash writes are scheduled through an MPSL
/// timeslot, so the SoftDevice Controller keeps running while a page is
/// erased or written.
pub fn mpsl_timeslotted(
    spawner: Spawner,
    p: mpsl::Peripherals<'static>,
) -> &'static MultiprotocolServiceLayer<'static> {
    static MPSL: StaticCell<MultiprotocolServiceLayer> = StaticCell::new();
    static SESSIONS: StaticCell<mpsl::SessionMem<1>> = StaticCell::new();
    let mpsl = MPSL.init(
        mpsl::MultiprotocolServiceLayer::with_timeslots(
            p,
            Irqs,
            lfclk_config(),
            SESSIONS.init(mpsl::SessionMem::new()),
        )
        .expect("MPSL clock configuration is valid"),
    );
    spawn(spawner, mpsl);
    mpsl
}

fn spawn(spawner: Spawner, mpsl: &'static MultiprotocolServiceLayer<'static>) {
    spawner.spawn(mpsl_task(mpsl).expect("the MPSL task pool is not exhausted"));
}

/// The radio's random number generator; the SDC borrows it.
pub fn rng(p: Peri<'static, peripherals::RNG>) -> rng::Rng<'static, Async> {
    rng::Rng::new(p, Irqs)
}

/// Builds the SoftDevice Controller, borrowing its RNG and working memory so
/// the caller keeps both alive for as long as the stack.
pub fn build_sdc<'d, const N: usize>(
    p: sdc::Peripherals<'d>,
    rng: &'d mut rng::Rng<Async>,
    mpsl: &'d MultiprotocolServiceLayer,
    mem: &'d mut sdc::Mem<N>,
) -> Result<sdc::SoftdeviceController<'d>, nrf_sdc::Error> {
    sdc::Builder::new()?
        .support_adv()
        .support_peripheral()
        .support_dle_peripheral()
        .support_phy_update_peripheral()
        .support_le_2m_phy()
        .peripheral_count(1)?
        .buffer_cfg(L2CAP_MTU, L2CAP_MTU, L2CAP_TXQ, L2CAP_RXQ)?
        .build(p, rng, mpsl, mem)
}

/// A static random address derived from the chip's FICR device id, with the
/// two top address bits set so the controller treats it as a static address.
pub fn static_address() -> Address {
    let ficr = pac::FICR;
    let high = u64::from(ficr.deviceid(1).read());
    let device_id = high << 32 | u64::from(ficr.deviceid(0).read());
    let device_id = device_id | 0x0000_c000_0000_0000;
    let bytes = device_id.to_le_bytes();
    let addr = BdAddr::new([bytes[0], bytes[1], bytes[2], bytes[3], bytes[4], bytes[5]]);
    Address::random(addr.0)
}

/// Builds the trouble host stack: one peripheral connection, two channels,
/// and the address [`static_address`] derives.
pub fn stack<'d>(
    controller: sdc::SoftdeviceController<'d>,
    resources: &'d mut HostResources<DefaultPacketPool, 1, 2>,
) -> Stack<'d, sdc::SoftdeviceController<'d>, DefaultPacketPool> {
    trouble_host::new(controller, resources)
        .set_random_address(static_address())
        .build()
}

/// Reset-only panic path. The documented way to re-enter the Open Bootloader
/// is a magic value in GPREGRET (0xB1 in the nRF5 SDK bootloader), but the
/// factory image on this dongle is not one of the referenced sources, so the
/// magic is unverified: RMK's 0x57 belongs to Adafruit's bootloader. A panic
/// therefore reboots the application; DFU entry stays a physical
/// RESET-and-replug.
#[panic_handler]
fn panic(_info: &core::panic::PanicInfo) -> ! {
    cortex_m::peripheral::SCB::sys_reset()
}

/// Same fail-safe for the hard fault vector: reset instead of spinning in the
/// default handler.
#[cortex_m_rt::exception]
unsafe fn HardFault(_frame: &cortex_m_rt::ExceptionFrame) -> ! {
    cortex_m::peripheral::SCB::sys_reset()
}
