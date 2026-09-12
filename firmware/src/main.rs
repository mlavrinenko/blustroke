//! Phase-1 gate firmware: MPSL + SoftDevice Controller as a BLE peripheral and
//! an embassy-usb HID boot keyboard in one image, launched at flash `0x1000`
//! behind the PCA10059 Open Bootloader.
//!
//! The BLE half lives in [`ble`]: a trouble-host GATT server whose RX
//! characteristic accepts `proto` frames only from a bonded, encrypted peer.
//! `Text` frames are turned into HID strokes by the BLE side and queued over
//! an `embassy-sync` channel; this module's USB task types them one at a time.
//! Nothing is typed at boot: the USB task blocks on the channel until a frame
//! arrives, so an idle gate never injects input.
//!
//! SW1 (`P1.06`, active low, internal pull-up) is the pairing button and the
//! RGB blue LED (`P0.12`, active low) shows the open pairing window. Green
//! (`P0.06`) blips when the radio seeds and confirms a long-press clear; the
//! red channel (`P0.08`) pulses when the seed wait is overdue. The patterns,
//! and the `stage-blink` diagnostic ladder, are documented on [`led`]. The
//! security model is documented on [`ble`].

#![no_std]
#![no_main]

mod ble;
mod led;
mod store;

use bt_hci::param::BdAddr;
use embassy_executor::Spawner;
use embassy_futures::join::join;
use embassy_nrf::gpio::{Input, Level, Output, OutputDrive, Pull};
use embassy_nrf::usb::vbus_detect::SoftwareVbusDetect;
use embassy_nrf::{bind_interrupts, pac, rng, usb};
use embassy_time::Timer;
use embassy_usb::class::hid::{
    HidBootProtocol, HidProtocolMode, HidSubclass, HidWriter, RequestHandler, State,
};
use embassy_usb::control::OutResponse;
use embassy_usb::{Builder, Config as UsbConfig};
use nrf_mpsl::MultiprotocolServiceLayer;
use nrf_sdc::{self as sdc, mpsl};
use proto::{RELEASE_REPORT, Stroke, press_report};
use static_cell::StaticCell;
use trouble_host::prelude::*;
use usbd_hid::descriptor::{KeyboardReport, SerializedDescriptor};

bind_interrupts!(struct Irqs {
    RNG => rng::InterruptHandler<embassy_nrf::peripherals::RNG>;
    EGU0_SWI0 => nrf_sdc::mpsl::LowPrioInterruptHandler;
    CLOCK_POWER => nrf_sdc::mpsl::ClockInterruptHandler;
    RADIO => nrf_sdc::mpsl::HighPrioInterruptHandler;
    TIMER0 => nrf_sdc::mpsl::HighPrioInterruptHandler;
    RTC0 => nrf_sdc::mpsl::HighPrioInterruptHandler;
    USBD => usb::InterruptHandler<embassy_nrf::peripherals::USBD>;
});

/// How many outgoing L2CAP buffers per link.
const L2CAP_TXQ: u8 = 3;
/// How many incoming L2CAP buffers per link.
const L2CAP_RXQ: u8 = 3;
/// Size of L2CAP packets: enough for one 251-byte data PDU.
const L2CAP_MTU: u16 = 251;

/// The MPSL needs its own task because `mpsl_run` is a driver loop the radio
/// interrupt hands work to.
#[embassy_executor::task]
async fn mpsl_task(mpsl: &'static MultiprotocolServiceLayer<'static>) -> ! {
    mpsl.run().await
}

fn build_sdc<'d, const N: usize>(
    p: sdc::Peripherals<'d>,
    rng: &'d mut rng::Rng<embassy_nrf::mode::Async>,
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
fn static_address() -> Address {
    let ficr = pac::FICR;
    let high = u64::from(ficr.deviceid(1).read());
    let device_id = high << 32 | u64::from(ficr.deviceid(0).read());
    let device_id = device_id | 0x0000_c000_0000_0000;
    let bytes = device_id.to_le_bytes();
    let addr = BdAddr::new([bytes[0], bytes[1], bytes[2], bytes[3], bytes[4], bytes[5]]);
    Address::random(addr.0)
}

/// HID control-request handler. The gate advertises a boot keyboard, so both
/// protocol modes are accepted and the current mode reports Boot.
struct HidRequestHandler;

impl RequestHandler for HidRequestHandler {
    fn get_protocol(&self) -> HidProtocolMode {
        HidProtocolMode::Boot
    }

    fn set_protocol(&mut self, protocol: HidProtocolMode) -> OutResponse {
        match protocol {
            HidProtocolMode::Boot | HidProtocolMode::Report => OutResponse::Accepted,
        }
    }
}

/// Consumes planned commands and writes 8-byte boot-protocol reports.
async fn keyboard_task<'d, D: embassy_usb::driver::Driver<'d>>(
    mut writer: HidWriter<'d, D, 8>,
    commands: ble::KeyboardReceiver,
) -> ! {
    writer.ready().await;
    loop {
        match commands.receive().await {
            ble::KeyboardCommand::Stroke(Stroke::Key { scancode, mods }) => {
                // The release report always follows the press, so even a chord
                // that holds Ctrl cannot leave the modifier down.
                let _ = writer.write(&press_report(mods, scancode)).await;
                Timer::after_millis(8).await;
                let _ = writer.write(&RELEASE_REPORT).await;
                Timer::after_millis(8).await;
            }
            // The only layout this gate ships never plans a layout switch.
            ble::KeyboardCommand::Stroke(Stroke::SwitchLayout { .. }) => {}
            ble::KeyboardCommand::ReleaseAll => {
                let _ = writer.write(&RELEASE_REPORT).await;
            }
        }
    }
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

    // The status LEDs are set up before any init stage so the `stage-blink`
    // ladder can mark the stages. Both are active low and start off. LD1 green
    // is shared between the boot blip and the SW1 task.
    let green = led::green(Output::new(p.P0_06, Level::High, OutputDrive::Standard));
    let red = Output::new(p.P0_08, Level::High, OutputDrive::Standard);
    #[cfg(feature = "stage-blink")]
    led::stage_green(green, 1).await;

    let mpsl_p =
        mpsl::Peripherals::new(p.RTC0, p.TIMER0, p.TEMP, p.PPI_CH19, p.PPI_CH30, p.PPI_CH31);
    let lfclk_cfg = mpsl::raw::mpsl_clock_lfclk_cfg_t {
        source: mpsl::raw::MPSL_CLOCK_LF_SRC_RC as u8,
        rc_ctiv: mpsl::raw::MPSL_RECOMMENDED_RC_CTIV as u8,
        rc_temp_ctiv: mpsl::raw::MPSL_RECOMMENDED_RC_TEMP_CTIV as u8,
        accuracy_ppm: mpsl::raw::MPSL_DEFAULT_CLOCK_ACCURACY_PPM as u16,
        skip_wait_lfclk_started: mpsl::raw::MPSL_DEFAULT_SKIP_WAIT_LFCLK_STARTED != 0,
    };
    // `with_timeslots` (not `new`): bond-store flash writes are scheduled
    // through an MPSL timeslot so the SoftDevice Controller keeps running
    // while a page is erased or written.
    static MPSL: StaticCell<MultiprotocolServiceLayer> = StaticCell::new();
    static MPSL_SESSIONS: StaticCell<mpsl::SessionMem<1>> = StaticCell::new();
    let mpsl = MPSL.init(
        mpsl::MultiprotocolServiceLayer::with_timeslots(
            mpsl_p,
            Irqs,
            lfclk_cfg,
            MPSL_SESSIONS.init(mpsl::SessionMem::new()),
        )
        .expect("MPSL clock configuration is valid"),
    );
    spawner.spawn(mpsl_task(mpsl).expect("the MPSL task pool is not exhausted"));
    #[cfg(feature = "stage-blink")]
    led::stage_green(green, 2).await;

    let sdc_p = sdc::Peripherals::new(
        p.PPI_CH17, p.PPI_CH18, p.PPI_CH20, p.PPI_CH21, p.PPI_CH22, p.PPI_CH23, p.PPI_CH24,
        p.PPI_CH25, p.PPI_CH26, p.PPI_CH27, p.PPI_CH28, p.PPI_CH29,
    );
    let mut rng = rng::Rng::new(p.RNG, Irqs);
    let mut sdc_mem = sdc::Mem::<4696>::new();
    let sdc = build_sdc(sdc_p, &mut rng, mpsl, &mut sdc_mem)
        .expect("SDC supports advertising and one peripheral link");
    #[cfg(feature = "stage-blink")]
    {
        led::stage_green(green, 3).await;
        led::stage_gap().await;
    }

    // MPSL owns POWER, so the hardware VBUS detector never reports ready and
    // the USB pull-up is never enabled. The dongle is bus-powered by
    // definition, so report detected+ready up front.
    static VBUS: StaticCell<SoftwareVbusDetect> = StaticCell::new();
    let vbus: &'static SoftwareVbusDetect = VBUS.init(SoftwareVbusDetect::new(true, true));
    let driver = usb::Driver::new(p.USBD, Irqs, vbus);
    let mut usb_config = UsbConfig::new(0x4c4b, 0x4253);
    usb_config.manufacturer = Some("blustroke");
    usb_config.product = Some("blustroke HID keyboard");
    usb_config.max_power = 100;
    usb_config.max_packet_size_0 = 64;
    usb_config.supports_remote_wakeup = true;
    usb_config.composite_with_iads = false;

    let mut config_descriptor = [0; 256];
    let mut bos_descriptor = [0; 256];
    let mut msos_descriptor = [0; 256];
    let mut control_buf = [0; 64];
    let mut request_handler = HidRequestHandler;
    let mut state = State::new();
    let mut builder = Builder::new(
        driver,
        usb_config,
        &mut config_descriptor,
        &mut bos_descriptor,
        &mut msos_descriptor,
        &mut control_buf,
    );
    let hid_config = embassy_usb::class::hid::Config {
        report_descriptor: KeyboardReport::desc(),
        request_handler: Some(&mut request_handler),
        poll_ms: 10,
        max_packet_size: 64,
        hid_subclass: HidSubclass::Boot,
        hid_boot_protocol: HidBootProtocol::Keyboard,
    };
    let writer = HidWriter::<_, 8>::new(&mut builder, &mut state, hid_config);
    let mut usb = builder.build();

    // SW1 has no external pull-up on the PCA10059, so the internal one is
    // required for a defined level when the button is released. LD2 blue is
    // the pairing window and starts off with the rest of the LEDs.
    let button = Input::new(p.P1_06, Pull::Up);
    let blue = Output::new(p.P0_12, Level::High, OutputDrive::Standard);

    let mut resources: HostResources<DefaultPacketPool, 1, 2> = HostResources::new();
    let stack = trouble_host::new(sdc, &mut resources)
        .set_random_address(static_address())
        .build();
    let mut peripheral = stack.peripheral();
    let runner = stack.runner();

    // The bond store owns NVMC for the rest of the program. `Flash::take`
    // only borrows MPSL; the writes go through its timeslot scheduler, so the
    // controller keeps running from the same handle.
    let store = store::BondStore::new(nrf_mpsl::Flash::take(mpsl, p.NVMC));

    let usb_task = async { join(usb.run(), keyboard_task(writer, ble::keyboard_receiver())).await };
    let ble_task = ble::run(
        &stack,
        &mut peripheral,
        runner,
        ble::Controls {
            button,
            blue,
            leds: led::Leds { green, red },
        },
        &store,
    );
    join(usb_task, ble_task).await;
}
