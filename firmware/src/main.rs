//! The gate image entry point: everything the image does lives in
//! [`firmware::gate`], so this file only starts the executor.

#![no_std]
#![no_main]

use embassy_executor::Spawner;

#[embassy_executor::main]
async fn main(spawner: Spawner) {
    firmware::gate::run(spawner).await;
}
