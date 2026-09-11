//! Durable bond storage: one `BondInformation` in the top two application
//! flash pages, read and written through [`nrf_mpsl::Flash`] so every write
//! runs inside an MPSL timeslot while the SoftDevice Controller keeps running.
//!
//! The framing is `sequential-storage`'s map, not a raw page: each store is
//! appended with a CRC and the page is only erased when it fills up, so a
//! power cut mid-write leaves the previous bond readable. Writes happen only
//! when a pairing completes or SW1 clears the bond — never per connection —
//! so the flash-wear budget follows pairings, not traffic.
//!
//! The store lives in the last two 4 KiB pages below the bootloader
//! (`0xDE000..0xE0000`); `firmware/memory.x` stops the image at `0xDE000` so
//! the linker can never place code in a page the store erases. Those constants
//! and the linker LENGTH are one decision in two files: change both together.

use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_sync::mutex::Mutex;
use nrf_mpsl::Flash;
use sequential_storage::cache::{Cache, Uncached};
use sequential_storage::map::{MapConfig, MapStorage, PostcardValue};
use trouble_host::prelude::BondInformation;

/// First byte of the reserved store region; mirrors `firmware/memory.x`.
const STORE_START: u32 = 0x000D_E000;

/// One past the store region, the bootloader's first byte.
const STORE_END: u32 = 0x000E_0000;

/// The only key in the bond map.
const BOND_KEY: u8 = 0;

/// Scratch for the key plus postcard value. A bond is a 16-byte LTK, an
/// identity and its flags — well under this, but postcard offers no static
/// bound for the foreign `BondInformation`.
const BOND_BUFFER_LEN: usize = 256;

/// The map's cache configuration: nothing is cached, so every call rereads
/// flash and the cache stays correct without extra state.
type BondCache = Cache<Uncached, Uncached, Uncached, u8>;

/// Carries the foreign [`BondInformation`] through `sequential-storage`'s
/// `PostcardValue`; the orphan rule forbids implementing the trait for the
/// type directly. Postcard encodes the newtype as its inner value.
#[derive(serde::Serialize, serde::Deserialize)]
struct StoredBond(BondInformation);

impl<'a> PostcardValue<'a> for StoredBond {}

/// Owns the flash map. Its methods take `&self` and share one async mutex:
/// the GATT task saves a new bond while the SW1 task erases one, and the two
/// can run at the same time.
pub(crate) struct BondStore {
    storage: Mutex<CriticalSectionRawMutex, MapStorage<u8, Flash<'static>, BondCache>>,
}

impl BondStore {
    /// Wraps the taken flash in the bond map over the reserved pages.
    pub(crate) fn new(flash: Flash<'static>) -> Self {
        Self {
            storage: Mutex::new(MapStorage::new(
                flash,
                MapConfig::new(STORE_START..STORE_END),
                Cache::new_uncached(),
            )),
        }
    }

    /// Reads the persisted bond, if any. Called once at boot before
    /// advertising; a corrupt or torn store reads as no bond.
    pub(crate) async fn restore(&self) -> Option<BondInformation> {
        let mut buffer = [0u8; BOND_BUFFER_LEN];
        let mut storage = self.storage.lock().await;
        match storage
            .fetch_item::<StoredBond>(&mut buffer, &BOND_KEY)
            .await
        {
            Ok(Some(stored)) => Some(stored.0),
            _ => None,
        }
    }

    /// Appends the bond, replacing any earlier copy. A failed write leaves the
    /// previous bond in flash; the caller still holds the new one in RAM.
    pub(crate) async fn save(&self, bond: &BondInformation) {
        let mut buffer = [0u8; BOND_BUFFER_LEN];
        let mut storage = self.storage.lock().await;
        let _ = storage
            .store_item(&mut buffer, &BOND_KEY, &StoredBond(bond.clone()))
            .await;
    }

    /// Erases the persisted bond so the next connection can pair again.
    pub(crate) async fn clear(&self) {
        let mut buffer = [0u8; BOND_BUFFER_LEN];
        let mut storage = self.storage.lock().await;
        let _ = storage.remove_item(&mut buffer, &BOND_KEY).await;
    }
}
