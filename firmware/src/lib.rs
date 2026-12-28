//! Shared firmware code. The gate image (`main.rs`) is a thin entry point over
//! these modules, so a change to the radio path lands once.

#![no_std]

pub mod ble;
pub mod bringup;
mod entropy;
pub mod gate;
pub mod led;
pub mod store;
