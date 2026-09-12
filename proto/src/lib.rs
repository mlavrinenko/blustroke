//! The blustroke wire protocol.
//!
//! The phone (or the host CLI) sends UTF-8 text *snapshots*; the dongle keeps
//! the shadow copy, computes the minimal correction, and types it over USB
//! HID. Only this crate knows the bytes, so the implementations cannot drift:
//! `proto` builds for `thumbv7em-none-eabi` and for the host alike.
//!
//! Frames decode without allocation: the result borrows from the input
//! buffer, so the firmware can parse into a fixed accumulation buffer.

#![cfg_attr(not(feature = "std"), no_std)]

// The test harness links `std`; name it so tests can use `String` and
// `to_string` without pulling the `std` feature into the firmware build.
#[cfg(test)]
extern crate std;

mod diff;
mod frame;
mod layout;

pub use diff::plan;
pub use frame::{DecodeError, EncodeError, Frame, MAX_FRAME_LEN, MAX_TEXT_LEN, version_bytes};
pub use layout::{
    ARROW_DOWN, ARROW_LEFT, ARROW_RIGHT, ARROW_UP, BACKSPACE, CAPS_LOCK, DEFAULT_CHORD_KEYS,
    DELETE, END, ENTER, ESCAPE, HOME, Layout, MAX_STROKES_PER_CHAR, MODIFIER_USAGE_FIRST,
    MODIFIER_USAGE_LAST, Mods, PAGE_DOWN, PAGE_UP, RELEASE_REPORT, Stroke, Strokes, TAB,
    UnknownChar, UsEnglish, is_chord_key, press_report,
};

/// The GATT service the dongle advertises.
pub const SERVICE_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e1;

/// The writable characteristic that carries frames to the dongle.
pub const RX_CHARACTERISTIC_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e2;

/// The read-only characteristic carrying the dongle's protocol version.
pub const VERSION_CHARACTERISTIC_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e3;

/// The protocol version this build speaks. Bump it when the wire changes and
/// the app needs to gate a feature on the dongle's reply.
pub const PROTOCOL_VERSION: u8 = 1;
