//! Shared firmware code. The gate image (`main.rs`) and the diagnostic bisect
//! images (`bin/ble_only.rs`, `bin/led_stage.rs`) are thin binaries over these
//! modules, so a change to the radio path lands once.
//!
//! [`ble`] is the gate's BLE half, [`led`] the status-LED patterns, [`store`]
//! the bond journal, [`bringup`] the MPSL/SDC/trouble bring-up and the fault
//! handlers, and [`bisect`] the diagnostic images' shared body.

#![no_std]

pub mod bisect;
pub mod ble;
pub mod bringup;
pub mod gate;
pub mod led;
pub mod store;
