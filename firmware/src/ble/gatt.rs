//! The `proto` GATT service: its attribute table and the bonded-only write
//! gate that decides whether an RX write is served.

use trouble_host::prelude::*;

use crate::store::BondStore;

use super::frames::{FrameReceiver, release_all};
use super::pairing::store_bond;

#[gatt_server]
pub(super) struct Server {
    proto: ProtoService,
}

/// The `proto` GATT service; the macro takes literal UUIDs, so the values here
/// mirror the crate's constants and readers discover them from the table.
#[gatt_service(uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1")]
struct ProtoService {
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e2",
        write,
        write_without_response
    )]
    rx: heapless::Vec<u8, 251>,
    /// Read-only protocol version, the shared `proto` version frame.
    #[characteristic(
        uuid = "b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e3",
        read,
        value = proto::version_bytes(proto::PROTOCOL_VERSION)
    )]
    version: [u8; 4],
}

/// The bonded-only write gate. Trouble has no permission level that means
/// "bonded": `EncryptionRequired` is satisfied by unauthenticated Just Works,
/// so the bond check is ours.
fn authorized(conn: &GattConnection<'_, '_, DefaultPacketPool>) -> bool {
    let raw = conn.raw();
    raw.is_bonded_peer() && raw.security_level().is_ok_and(|level| level.encrypted())
}

/// Handles each connection's GATT events until it disconnects.
pub(super) async fn gatt_events_task(
    server: &Server<'_>,
    conn: &GattConnection<'_, '_, DefaultPacketPool>,
    frames: &mut FrameReceiver,
    store: &BondStore,
) -> Result<(), Error> {
    let rx_handle = server.proto.rx.handle;
    loop {
        match conn.next().await {
            GattConnectionEvent::Disconnected { .. } => {
                // The safety net: whatever the peer left queued is followed by
                // a release, so a dropped link cannot hold a key down.
                release_all().await;
                return Ok(());
            }
            // Never log the bond; only its presence matters here. Persist
            // before publishing it, so a reset right after a pairing still
            // finds it on flash.
            GattConnectionEvent::PairingComplete {
                bond: Some(bond), ..
            } => {
                store.save(&bond).await;
                store_bond(bond);
            }
            GattConnectionEvent::PairingComplete { bond: None, .. } => {}
            GattConnectionEvent::Gatt { event } => {
                let reply = match event {
                    GattEvent::Write(event) if event.handle() == rx_handle => {
                        if !authorized(conn) {
                            conn.raw().disconnect();
                            event.reject(AttErrorCode::INSUFFICIENT_AUTHENTICATION)
                        } else {
                            let appended = event.with_data(|_offset, data| frames.append(data));
                            if appended {
                                frames.drain().await;
                                event.accept()
                            } else {
                                event.reject(AttErrorCode::UNLIKELY_ERROR)
                            }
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
