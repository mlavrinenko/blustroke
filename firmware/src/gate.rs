//! Phase-1 gate firmware: MPSL + SoftDevice Controller as a BLE peripheral and
//! an embassy-usb HID boot keyboard in one image, launched at flash `0x1000`
//! behind the PCA10059 Open Bootloader.
//!
//! The BLE half lives in [`crate::ble`]: a trouble-host GATT server whose RX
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
//! and the `stage-blink` diagnostic ladder, are documented on
//! [`crate::led`]. The security model is documented on [`crate::ble`].

use crate::{ble, bringup, led, store};
use embassy_executor::Spawner;
use embassy_futures::join::join;
use embassy_nrf::gpio::{Input, Level, Output, OutputDrive, Pull};
use embassy_nrf::usb;
use embassy_nrf::usb::vbus_detect::SoftwareVbusDetect;
use embassy_time::Timer;
use embassy_usb::class::hid::{
    HidBootProtocol, HidProtocolMode, HidSubclass, HidWriter, RequestHandler, State,
};
use embassy_usb::control::OutResponse;
use embassy_usb::{Builder, Config as UsbConfig};
use proto::{Mods, RELEASE_REPORT, Stroke, press_report};
use static_cell::StaticCell;
use trouble_host::prelude::{DefaultPacketPool, HostResources};
use usbd_hid::descriptor::{KeyboardReport, SerializedDescriptor};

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
                if scancode == 0 {
                    // A modifier-only hotkey (Alt+Shift): the host switches on
                    // the second modifier going down, so stage the bits instead
                    // of presenting them all at once. Shift goes last because
                    // the common host hotkeys are Alt+Shift and Ctrl+Shift.
                    let mut held = 0_u8;
                    for bit in [
                        Mods::CTRL,
                        Mods::RCTRL,
                        Mods::ALT,
                        Mods::RALT,
                        Mods::GUI,
                        Mods::RGUI,
                        Mods::SHIFT,
                        Mods::RSHIFT,
                    ] {
                        if mods.bits() & bit.bits() != 0 {
                            held |= bit.bits();
                            let _ = writer.write(&press_report(Mods::from_bits(held), 0)).await;
                            Timer::after_millis(8).await;
                        }
                    }
                    let _ = writer.write(&RELEASE_REPORT).await;
                    Timer::after_millis(8).await;
                } else {
                    // The release report always follows the press, so even a
                    // chord that holds Ctrl cannot leave the modifier down.
                    let _ = writer.write(&press_report(mods, scancode)).await;
                    Timer::after_millis(8).await;
                    let _ = writer.write(&RELEASE_REPORT).await;
                    Timer::after_millis(8).await;
                }
            }
            // The only layout this gate ships never plans a layout switch.
            ble::KeyboardCommand::Stroke(Stroke::SwitchLayout { .. }) => {}
            ble::KeyboardCommand::ReleaseAll => {
                let _ = writer.write(&RELEASE_REPORT).await;
            }
        }
    }
}

pub async fn run(spawner: Spawner) {
    // `cortex-m-rt` never relocates the vector table, and this bootloader does
    // not do it for the application either, so every interrupt would vector
    // through the MBR at 0x0. Point VTOR at our table and clear PRIMASK.
    unsafe {
        core::ptr::write_volatile(0xE000_ED08 as *mut u32, 0x1000);
        cortex_m::interrupt::enable();
    }

    let (board, radio) = bringup::split(embassy_nrf::init(Default::default()));

    // The status LEDs are set up before any init stage so the `stage-blink`
    // ladder can mark the stages. Both are active low and start off. LD1 green
    // is shared between the boot blip and the SW1 task.
    let green = led::green(Output::new(board.green, Level::High, OutputDrive::Standard));
    let red = Output::new(board.red, Level::High, OutputDrive::Standard);
    // Stage 0, busy-waited before any timer: the LED and the CPU are up even
    // if the time driver never is.
    #[cfg(feature = "stage-blink")]
    led::stage_zero(green);
    #[cfg(feature = "stage-blink")]
    led::stage_green(green, 1).await;

    // `with_timeslots` (not plain): bond-store flash writes are scheduled
    // through an MPSL timeslot so the SoftDevice Controller keeps running
    // while a page is erased or written.
    let mpsl = bringup::mpsl_timeslotted(spawner, radio.mpsl);
    #[cfg(feature = "stage-blink")]
    led::stage_green(green, 2).await;

    let mut rng = bringup::rng(radio.rng);
    let mut mem = nrf_sdc::Mem::<4696>::new();
    let sdc = bringup::build_sdc(radio.sdc, &mut rng, mpsl, &mut mem)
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
    let driver = usb::Driver::new(board.usbd, bringup::Irqs, vbus);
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
    let button = Input::new(board.button, Pull::Up);
    let blue = Output::new(board.blue, Level::High, OutputDrive::Standard);

    let mut resources: HostResources<DefaultPacketPool, 1, 2> = HostResources::new();
    let stack = bringup::stack(sdc, &mut resources);
    let mut peripheral = stack.peripheral();
    let runner = stack.runner();

    // The bond store owns NVMC for the rest of the program. `Flash::take`
    // only borrows MPSL; the writes go through its timeslot scheduler, so the
    // controller keeps running from the same handle.
    let store = store::BondStore::new(nrf_mpsl::Flash::take(mpsl, board.nvmc));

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
