//! BLE transport: find the dongle, then write frames to its RX characteristic.

use std::time::Duration;

use btleplug::api::{
    Central, Characteristic, Manager as _, Peripheral as _, ScanFilter, WriteType,
};
use btleplug::platform::{Adapter, Manager, Peripheral};
use proto::{RX_CHARACTERISTIC_UUID, SERVICE_UUID};
use thiserror::Error;
use uuid::Uuid;

const SCAN_ROUNDS: u8 = 10;

const SCAN_INTERVAL: Duration = Duration::from_millis(500);

/// Largest payload an ATT write may carry without an MTU exchange.
const ATT_WRITE_PAYLOAD: usize = 20;

#[derive(Debug, Error)]
pub enum BleError {
    #[error("no Bluetooth adapter found")]
    NoAdapter,
    #[error("no blustroke dongle found; is it powered and advertising?")]
    NotFound,
    #[error("dongle has no RX characteristic")]
    NoCharacteristic,
    #[error("BLE runtime error: {0}")]
    Runtime(#[from] std::io::Error),
    #[error("BLE error: {0}")]
    Btle(#[from] btleplug::Error),
}

pub trait Transport {
    fn write(&mut self, frame: &[u8]) -> Result<(), BleError>;
}

pub struct BleTransport {
    runtime: tokio::runtime::Runtime,
    peripheral: Peripheral,
    characteristic: Characteristic,
}

impl BleTransport {
    /// Scans for the dongle's service, connects, and finds the RX characteristic.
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

async fn find_advertised(adapter: &Adapter, service: Uuid) -> Result<Option<Peripheral>, BleError> {
    for peripheral in adapter.peripherals().await? {
        if advertises(&peripheral, service).await? {
            return Ok(Some(peripheral));
        }
    }
    Ok(None)
}

async fn advertises(peripheral: &Peripheral, service: Uuid) -> Result<bool, BleError> {
    let Some(properties) = peripheral.properties().await? else {
        return Ok(false);
    };
    Ok(properties.services.contains(&service))
}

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
