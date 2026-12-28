//! Seed the BLE host before the controller takes ownership of the hardware RNG.

use core::cell::RefCell;

use embassy_crypto_rustcrypto as _;
use embassy_nrf::{mode::Async, rng::Rng};
use embassy_sync::blocking_mutex::{Mutex, raw::CriticalSectionRawMutex};
use rand_chacha::{
    ChaCha20Rng,
    rand_core::{RngCore, SeedableRng},
};

static HOST_RNG: Mutex<CriticalSectionRawMutex, RefCell<Option<ChaCha20Rng>>> =
    Mutex::new(RefCell::new(None));

pub(crate) fn init(hardware: &mut Rng<'_, Async>) {
    let mut seed = [0; 32];
    hardware.blocking_fill_bytes(&mut seed);
    HOST_RNG.lock(|slot| slot.replace(Some(ChaCha20Rng::from_seed(seed))));
}

struct HostEntropy;

impl embassy_crypto::driver::Rng for HostEntropy {
    fn fill_bytes(buf: &mut [u8]) {
        HOST_RNG.lock(|slot| {
            slot.borrow_mut()
                .as_mut()
                .expect("host RNG must be seeded before BLE startup")
                .fill_bytes(buf);
        });
    }
}

embassy_crypto::rng_impl!(HostEntropy);
