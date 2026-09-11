//! Phase-1 gate firmware: MPSL + SoftDevice Controller as a BLE peripheral and
//! an embassy-usb HID boot keyboard in one image, launched at flash `0x1000`
//! behind the PCA10059 Open Bootloader.
//!
//! The BLE side runs a trouble-host GATT server with one writable
//! characteristic carrying `proto` frames. A `Text` frame is turned into HID
//! strokes with `proto::diff::plan`/`proto::layout::UsEnglish` and queued over
//! an `embassy-sync` channel for the USB task, which types them one at a time.
//! Nothing is typed at boot: the USB task blocks on the channel until a frame
//! arrives, so an idle gate never injects input.

#![no_std]
#![no_main]

use bt_hci::param::BdAddr;
use embassy_executor::Spawner;
use embassy_futures::join::join;
use embassy_nrf::usb::vbus_detect::SoftwareVbusDetect;
use embassy_nrf::{bind_interrupts, pac, rng, usb};
use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_sync::channel::{Channel, Receiver};
use embassy_time::Timer;
use embassy_usb::class::hid::{
    HidBootProtocol, HidProtocolMode, HidSubclass, HidWriter, RequestHandler, State,
};
use embassy_usb::control::OutResponse;
use embassy_usb::{Builder, Config as UsbConfig};
use nrf_mpsl::MultiprotocolServiceLayer;
use nrf_sdc::{self as sdc, mpsl};
use proto::{DecodeError, Frame, MAX_FRAME_LEN, MAX_TEXT_LEN, Stroke, UsEnglish, plan};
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

/// Largest plan `proto::diff::plan` can emit: every old character backspaced
/// plus every new character typed, one stroke each on `UsEnglish`.
const MAX_PLAN_STROKES: usize = 2 * MAX_TEXT_LEN;

/// Bytes of an encoded frame plus its two-byte length prefix.
const FRAME_BUF_LEN: usize = MAX_FRAME_LEN + 2;

/// Strokes waiting to be typed. Sized so one maximum plan fits without loss.
const STROKE_QUEUE: usize = MAX_PLAN_STROKES;

static STROKES: Channel<CriticalSectionRawMutex, Stroke, STROKE_QUEUE> = Channel::new();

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

/// Accumulates `proto` frames written to the RX characteristic and turns each
/// text snapshot into HID strokes.
struct FrameReceiver {
    buffer: heapless::Vec<u8, FRAME_BUF_LEN>,
    shadow: heapless::String<MAX_TEXT_LEN>,
}

impl FrameReceiver {
    fn new() -> Self {
        Self {
            buffer: heapless::Vec::new(),
            shadow: heapless::String::new(),
        }
    }

    /// Appends one ATT write payload. Returns false only if the payload
    /// cannot fit even an empty accumulation buffer.
    fn append(&mut self, data: &[u8]) -> bool {
        if self.buffer.extend_from_slice(data).is_err() {
            self.buffer.clear();
            if self.buffer.extend_from_slice(data).is_err() {
                return false;
            }
        }
        true
    }

    /// Drains every complete frame the buffer now holds. Waits for the USB
    /// task to finish an earlier snapshot before planning the next one, so a
    /// plan never overruns the stroke queue.
    async fn drain(&mut self) {
        loop {
            let (frame, consumed) = match Frame::decode(&self.buffer) {
                Ok(parsed) => parsed,
                Err(DecodeError::Incomplete) => break,
                Err(_) => {
                    self.buffer.clear();
                    break;
                }
            };
            if let Frame::Text(text) = frame {
                while !STROKES.is_empty() {
                    Timer::after_millis(5).await;
                }
                type_snapshot(&mut self.shadow, text);
            }
            self.buffer.drain(..consumed);
        }
    }
}

/// Plans `text` against the `shadow` snapshot and queues the strokes. The
/// shadow advances only when the whole tail was typable.
fn type_snapshot(shadow: &mut heapless::String<MAX_TEXT_LEN>, text: &str) {
    let planned = plan(shadow, text, &UsEnglish, |stroke| {
        let _ = STROKES.try_send(stroke);
    });
    if planned.is_ok() {
        shadow.clear();
        let _ = shadow.push_str(text);
    }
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

/// Consumes planned strokes and writes 8-byte boot-protocol reports.
async fn keyboard_task<'d, D: embassy_usb::driver::Driver<'d>>(
    mut writer: HidWriter<'d, D, 8>,
    strokes: Receiver<'static, CriticalSectionRawMutex, Stroke, STROKE_QUEUE>,
) -> ! {
    writer.ready().await;
    loop {
        match strokes.receive().await {
            Stroke::Key { scancode, mods } => {
                let report = [mods.bits(), 0, scancode, 0, 0, 0, 0, 0];
                let _ = writer.write(&report).await;
                Timer::after_millis(8).await;
                let _ = writer.write(&[0; 8]).await;
                Timer::after_millis(8).await;
            }
            // The only layout this gate ships never plans a layout switch.
            Stroke::SwitchLayout { .. } => {}
        }
    }
}

#[gatt_server]
struct Server {
    proto: ProtoService,
}

/// Mirrors `proto::SERVICE_UUID`/`proto::RX_CHARACTERISTIC_UUID`; the macro
/// only takes literal UUIDs. The advertised list carries the service UUID, and
/// the host CLI discovers the characteristic from the GATT table.
#[gatt_service(uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1")]
struct ProtoService {
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e2",
        write,
        write_without_response
    )]
    rx: heapless::Vec<u8, 251>,
}

/// Advertises the gate's name and service UUID, then waits for a central to
/// connect. The name goes in the scan response because a 128-bit UUID plus the
/// flags already spend most of the 31-byte advertisement payload.
async fn advertise<'values, 'server, C: Controller>(
    peripheral: &mut Peripheral<'values, C, DefaultPacketPool>,
    server: &'server Server<'values>,
) -> Result<GattConnection<'values, 'server, DefaultPacketPool>, BleHostError<C::Error>> {
    let mut adv_data = [0; 31];
    let adv_len = AdStructure::encode_slice(
        &[
            AdStructure::Flags(LE_GENERAL_DISCOVERABLE | BR_EDR_NOT_SUPPORTED),
            AdStructure::CompleteServiceUuids128(&[proto::SERVICE_UUID.to_le_bytes()]),
        ],
        &mut adv_data[..],
    )?;
    let mut scan_data = [0; 31];
    let scan_len = AdStructure::encode_slice(
        &[AdStructure::CompleteLocalName(b"blustroke")],
        &mut scan_data[..],
    )?;

    let advertiser = peripheral
        .advertise(
            &Default::default(),
            Advertisement::ConnectableScannableUndirected {
                adv_data: &adv_data[..adv_len],
                scan_data: &scan_data[..scan_len],
            },
        )
        .await?;
    let conn = advertiser.accept().await?.with_attribute_server(server)?;
    Ok(conn)
}

/// Handles each connection's GATT events until it disconnects.
async fn gatt_events_task(
    server: &Server<'_>,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    frames: &mut FrameReceiver,
) -> Result<(), Error> {
    let rx_handle = server.proto.rx.handle;
    loop {
        match conn.next().await {
            GattConnectionEvent::Disconnected { .. } => return Ok(()),
            GattConnectionEvent::Gatt { event } => {
                let reply = match event {
                    GattEvent::Write(event) if event.handle() == rx_handle => {
                        let appended = event.with_data(|_offset, data| frames.append(data));
                        if appended {
                            frames.drain().await;
                            event.accept()
                        } else {
                            event.reject(AttErrorCode::UNLIKELY_ERROR)
                        }
                    }
                    _ => event.accept(),
                };
                if let Ok(reply) = reply {
                    let _ = reply.send().await;
                }
            }
            _ => {}
        }
    }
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
    let mut frames = FrameReceiver::new();
    loop {
        match advertise(peripheral, server).await {
            Ok(conn) => {
                let _ = gatt_events_task(server, &conn, &mut frames).await;
            }
            Err(_) => Timer::after_millis(500).await,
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

    let mpsl_p =
        mpsl::Peripherals::new(p.RTC0, p.TIMER0, p.TEMP, p.PPI_CH19, p.PPI_CH30, p.PPI_CH31);
    let lfclk_cfg = mpsl::raw::mpsl_clock_lfclk_cfg_t {
        source: mpsl::raw::MPSL_CLOCK_LF_SRC_RC as u8,
        rc_ctiv: mpsl::raw::MPSL_RECOMMENDED_RC_CTIV as u8,
        rc_temp_ctiv: mpsl::raw::MPSL_RECOMMENDED_RC_TEMP_CTIV as u8,
        accuracy_ppm: mpsl::raw::MPSL_DEFAULT_CLOCK_ACCURACY_PPM as u16,
        skip_wait_lfclk_started: mpsl::raw::MPSL_DEFAULT_SKIP_WAIT_LFCLK_STARTED != 0,
    };
    static MPSL: StaticCell<MultiprotocolServiceLayer> = StaticCell::new();
    let mpsl = MPSL.init(
        mpsl::MultiprotocolServiceLayer::new(mpsl_p, Irqs, lfclk_cfg)
            .expect("MPSL clock configuration is valid"),
    );
    spawner.spawn(mpsl_task(mpsl).expect("the MPSL task pool is not exhausted"));

    let sdc_p = sdc::Peripherals::new(
        p.PPI_CH17, p.PPI_CH18, p.PPI_CH20, p.PPI_CH21, p.PPI_CH22, p.PPI_CH23, p.PPI_CH24,
        p.PPI_CH25, p.PPI_CH26, p.PPI_CH27, p.PPI_CH28, p.PPI_CH29,
    );
    let mut rng = rng::Rng::new(p.RNG, Irqs);
    let mut sdc_mem = sdc::Mem::<4696>::new();
    let sdc = build_sdc(sdc_p, &mut rng, mpsl, &mut sdc_mem)
        .expect("SDC supports advertising and one peripheral link");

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

    let mut resources: HostResources<DefaultPacketPool, 1, 2> = HostResources::new();
    let stack = trouble_host::new(sdc, &mut resources)
        .set_random_address(static_address())
        .build();
    let mut peripheral = stack.peripheral();
    let runner = stack.runner();
    let server = Server::new_with_config(GapConfig::Peripheral(PeripheralConfig {
        name: "blustroke",
        appearance: &appearance::human_interface_device::KEYBOARD,
    }))
    .expect("the GAP configuration is valid");

    let usb_task = async { join(usb.run(), keyboard_task(writer, STROKES.receiver())).await };
    let ble_task = async { join(run_host(runner), run_gatt(&server, &mut peripheral)).await };
    join(usb_task, ble_task).await;
}
