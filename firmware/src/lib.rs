//! Shared firmware code. The gate image (`main.rs`) is a thin entry point over
//! these modules, so a change to the radio path lands once.
//!
//! [`ble`] is the gate's BLE half, [`led`] the status-LED patterns, [`store`]
//! the bond journal, and [`bringup`] the MPSL/SDC/trouble bring-up and the
//! fault handlers.

#![no_std]

pub mod ble;
pub mod bringup;
pub mod gate;
pub mod led;
pub mod store;
