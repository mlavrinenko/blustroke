//! BLE transport: find the dongle, then write frames to its RX characteristic.

use std::time::Duration;

use btleplug::api::{
    Central, Characteristic, Manager as _, Peripheral as _, ScanFilter, WriteType,
};
use btleplug::platform::{Adapter, Manager, Peripheral};
use proto::{RX_CHARACTERISTIC_UUID, SERVICE_UUID};
use thiserror::Error;
use uuid::Uuid;

/// How long to wait for the dongle's advertisement, in scan rounds.
const SCAN_ROUNDS: u8 = 10;

/// Delay between scan rounds.
const SCAN_INTERVAL: Duration = Duration::from_millis(500);

/// Largest payload an ATT write may carry without an MTU exchange.
///
/// The ATT default MTU is 23 bytes; a write request spends 3 on its header.
/// `btleplug::api::Peripheral::mtu()` is not usable here: on `BlueZ` it unwraps
/// an `Option` the backend never fills (`btleplug-0.13.0/src/bluez/peripheral.rs:145`),
/// so it can panic. The spec minimum is the safe choice for every adapter.
const ATT_WRITE_PAYLOAD: usize = 20;

/// Errors from finding or writing to the dongle.
#[derive(Debug, Error)]
pub enum BleError {
    /// The host has no Bluetooth adapter.
    #[error("no Bluetooth adapter found")]
    NoAdapter,
    /// The dongle did not appear while scanning.
    #[error("no blustroke dongle found; is it powered and advertising?")]
    NotFound,
    /// The dongle's GATT table lacks the RX characteristic.
    #[error("dongle has no RX characteristic")]
    NoCharacteristic,
    /// The async runtime the BLE stack needs could not start.
    #[error("BLE runtime error: {0}")]
    Runtime(#[from] std::io::Error),
    /// btleplug reported an error.
    #[error("BLE error: {0}")]
    Btle(#[from] btleplug::Error),
}

/// Writes encoded protocol frames somewhere.
pub trait Transport {
    /// Writes one frame.
    ///
    /// # Errors
    ///
    /// Returns [`BleError`] if the frame cannot be written.
    fn write(&mut self, frame: &[u8]) -> Result<(), BleError>;
}

/// The dongle, connected and discovered.
pub struct BleTransport {
    runtime: tokio::runtime::Runtime,
    peripheral: Peripheral,
    characteristic: Characteristic,
}

impl BleTransport {
    /// Scans for the dongle's service, connects, and finds the RX characteristic.
    ///
    /// # Errors
    ///
    /// Returns [`BleError::NoAdapter`] with no Bluetooth adapter,
    /// [`BleError::NotFound`] when the dongle never advertises,
    /// [`BleError::NoCharacteristic`] when its GATT table lacks the RX
    /// characteristic, and [`BleError::Btle`] or [`BleError::Runtime`] for
    /// adapter or runtime failures.
    pub fn connect() -> Result<Self, BleError> {
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()?;
        let (peripheral, characteristic) = runtime.block_on(discover())?;
        Ok(Self {
            runtime,
            peripheral,
            characteristic,
        })
    }
}

impl Transport for BleTransport {
    fn write(&mut self, frame: &[u8]) -> Result<(), BleError> {
        for chunk in frame.chunks(ATT_WRITE_PAYLOAD) {
            self.runtime.block_on(self.peripheral.write(
                &self.characteristic,
                chunk,
                WriteType::WithResponse,
            ))?;
        }
        Ok(())
    }
}

/// First adapter on the machine; a dongle-typing CLI does not choose between them.
async fn adapter() -> Result<Adapter, BleError> {
    Manager::new()
        .await?
        .adapters()
        .await?
        .into_iter()
        .next()
        .ok_or(BleError::NoAdapter)
}

/// Scans until the dongle's service shows up.
async fn wait_for_dongle(adapter: &Adapter) -> Result<Peripheral, BleError> {
    let service = Uuid::from_u128(SERVICE_UUID);
    for _ in 0..SCAN_ROUNDS {
        if let Some(peripheral) = find_advertised(adapter, service).await? {
            return Ok(peripheral);
        }
        tokio::time::sleep(SCAN_INTERVAL).await;
    }
    Err(BleError::NotFound)
}

/// One scan round: returns the first peripheral advertising `service`.
async fn find_advertised(adapter: &Adapter, service: Uuid) -> Result<Option<Peripheral>, BleError> {
    for peripheral in adapter.peripherals().await? {
        if advertises(&peripheral, service).await? {
            return Ok(Some(peripheral));
        }
    }
    Ok(None)
}

/// Whether `peripheral`'s cached advertisement lists `service`.
async fn advertises(peripheral: &Peripheral, service: Uuid) -> Result<bool, BleError> {
    let Some(properties) = peripheral.properties().await? else {
        return Ok(false);
    };
    Ok(properties.services.contains(&service))
}

/// Connects and finds the characteristic frames are written to.
async fn connect_and_find_rx(
    peripheral: Peripheral,
) -> Result<(Peripheral, Characteristic), BleError> {
    peripheral.connect().await?;
    peripheral.discover_services().await?;
    let rx = Uuid::from_u128(RX_CHARACTERISTIC_UUID);
    let characteristic = peripheral
        .characteristics()
        .into_iter()
        .find(|characteristic| characteristic.uuid == rx)
        .ok_or(BleError::NoCharacteristic)?;
    Ok((peripheral, characteristic))
}

/// The whole connect sequence, kept apart from the runtime that drives it.
async fn discover() -> Result<(Peripheral, Characteristic), BleError> {
    let adapter = adapter().await?;
    adapter.start_scan(ScanFilter::default()).await?;
    let peripheral = wait_for_dongle(&adapter).await?;
    connect_and_find_rx(peripheral).await
}

#[cfg(test)]
mod tests {
    use super::ATT_WRITE_PAYLOAD;

    #[test]
    fn splits_a_long_frame_into_att_sized_payloads() {
        let frame = vec![0xab_u8; 780];
        let chunks: Vec<&[u8]> = frame.chunks(ATT_WRITE_PAYLOAD).collect();
        assert_eq!(chunks.len(), 39);
        assert!(chunks.iter().all(|chunk| chunk.len() <= ATT_WRITE_PAYLOAD));
        assert_eq!(chunks.concat(), frame);
    }

    #[test]
    fn keeps_a_short_frame_in_one_chunk() {
        let frame = [0x01, 0x02, 0x03];
        let chunks: Vec<&[u8]> = frame.chunks(ATT_WRITE_PAYLOAD).collect();
        assert_eq!(
            chunks.first().copied(),
            Some([0x01_u8, 0x02, 0x03].as_slice())
        );
    }
}
