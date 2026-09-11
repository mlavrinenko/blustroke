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

use bt_hci::param::BdAddr;
use embassy_executor::Spawner;
use embassy_futures::join::join;
use embassy_nrf::gpio::{Level, Output, OutputDrive};
use embassy_nrf::{bind_interrupts, pac, rng};
use embassy_time::Timer;
use nrf_mpsl::MultiprotocolServiceLayer;
use nrf_sdc::{self as sdc, mpsl};
use static_cell::StaticCell;
use trouble_host::prelude::*;

bind_interrupts!(struct Irqs {
    RNG => rng::InterruptHandler<embassy_nrf::peripherals::RNG>;
    EGU0_SWI0 => nrf_sdc::mpsl::LowPrioInterruptHandler;
    CLOCK_POWER => nrf_sdc::mpsl::ClockInterruptHandler;
    RADIO => nrf_sdc::mpsl::HighPrioInterruptHandler;
    TIMER0 => nrf_sdc::mpsl::HighPrioInterruptHandler;
    RTC0 => nrf_sdc::mpsl::HighPrioInterruptHandler;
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

#[gatt_server]
struct Server {
    proto: ProtoService,
}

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

/// Accepts every GATT event, including writes; the bisect only needs the link
/// to exist, not the frame plumbing.
async fn gatt_events_task(
    server: &Server<'_>,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
) -> Result<(), Error> {
    let rx_handle = server.proto.rx.handle;
    loop {
        match conn.next().await {
            GattConnectionEvent::Disconnected { .. } => return Ok(()),
            GattConnectionEvent::Gatt { event } => {
                let reply = match event {
                    GattEvent::Write(event) if event.handle() == rx_handle => event.accept(),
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
    loop {
        match advertise(peripheral, server).await {
            Ok(conn) => {
                let _ = gatt_events_task(server, &conn).await;
            }
            Err(_) => Timer::after_millis(500).await,
        }
    }
}

/// Reached only when the whole stack is up: blink all three LEDs together.
async fn heartbeat(
    mut green: Output<'static>,
    mut red: Output<'static>,
    mut blue: Output<'static>,
) -> ! {
    loop {
        green.set_high();
        red.set_high();
        blue.set_high();
        Timer::after_millis(300).await;
        green.set_low();
        red.set_low();
        blue.set_low();
        Timer::after_millis(300).await;
    }
}

/// Reset-only panic path, same as the gate image.
#[panic_handler]
fn panic(_info: &core::panic::PanicInfo) -> ! {
    cortex_m::peripheral::SCB::sys_reset()
}

/// Reset instead of spinning in the default handler.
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

    // Stage 0: prove the app runs at 0x1000 at all, with no interrupts: three
    // green blinks driven by a busy loop.
    let mut green = Output::new(p.P0_06, Level::High, OutputDrive::Standard);
    let mut red = Output::new(p.P0_08, Level::High, OutputDrive::Standard);
    let mut blue = Output::new(p.P0_12, Level::High, OutputDrive::Standard);
    for _ in 0..3 {
        green.set_low();
        cortex_m::asm::delay(12_800_000);
        green.set_high();
        cortex_m::asm::delay(12_800_000);
    }
    green.set_low();

    // Stage 0b: do timer interrupts arrive at all? Three blue blinks through
    // the embassy time driver (RTC1). If the blue never blinks, interrupts are
    // dead and every later await would hang too.
    for _ in 0..3 {
        blue.set_low();
        Timer::after_millis(200).await;
        blue.set_high();
        Timer::after_millis(200).await;
    }

    // Stage 1: MPSL init. Blue on when it survives (green stays on).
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
    blue.set_low();
    spawner.spawn(mpsl_task(mpsl).expect("the MPSL task pool is not exhausted"));

    // Stage 2: SDC build. Red on when it survives.
    let sdc_p = sdc::Peripherals::new(
        p.PPI_CH17, p.PPI_CH18, p.PPI_CH20, p.PPI_CH21, p.PPI_CH22, p.PPI_CH23, p.PPI_CH24,
        p.PPI_CH25, p.PPI_CH26, p.PPI_CH27, p.PPI_CH28, p.PPI_CH29,
    );
    let mut rng = rng::Rng::new(p.RNG, Irqs);
    let mut sdc_mem = sdc::Mem::<4696>::new();
    let sdc = build_sdc(sdc_p, &mut rng, mpsl, &mut sdc_mem)
        .expect("SDC supports advertising and one peripheral link");
    red.set_low();

    // Stage 3: trouble stack and the advertise loop. Heartbeat when running.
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

    join(
        async { join(run_host(runner), run_gatt(&server, &mut peripheral)).await },
        heartbeat(green, red, blue),
    )
    .await;
}
