//! The blustroke wire protocol: the frame codec, the layout tables and the
//! diff engine, shared by the phone, the host CLI and the dongle.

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
    UnknownChar, UsEnglish, is_chord_key, is_chord_scancode, press_report,
};

pub const SERVICE_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e1;

pub const RX_CHARACTERISTIC_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e2;

pub const VERSION_CHARACTERISTIC_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e3;

pub const PAIRING_STATE_CHARACTERISTIC_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e4;

pub const PAIRING_CONTROL_CHARACTERISTIC_UUID: u128 = 0xb17c_9a4e_2f5d_4c8b_9a1e_6d3f_0c2a_b7e5;

/// Bump it when the wire changes and the app needs to gate a feature on the
/// dongle's reply.
pub const PROTOCOL_VERSION: u8 = 5;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum PairingState {
    Unbonded = 0x00,
    /// SW1 opened the fresh-pair window, so the central may start pairing now.
    WindowOpen = 0x01,
    /// This peer is the stored bond, and the link is encrypted.
    Bonded = 0x02,
    /// This peer is the stored bond, but the link is not encrypted yet.
    Resume = 0x03,
    /// A bond is stored, but not for this peer.
    Foreign = 0x04,
    /// A pairing completed on this link with `bond: None`: the peer paired
    /// with a non-bondable dongle and stored nothing.
    PairedNoBond = 0x05,
}

impl PairingState {
    pub const fn as_byte(self) -> u8 {
        self as u8
    }

    /// Unknown values are `None` so a future firmware cannot make this build
    /// guess.
    pub const fn from_byte(byte: u8) -> Option<Self> {
        match byte {
            0x00 => Some(Self::Unbonded),
            0x01 => Some(Self::WindowOpen),
            0x02 => Some(Self::Bonded),
            0x03 => Some(Self::Resume),
            0x04 => Some(Self::Foreign),
            0x05 => Some(Self::PairedNoBond),
            _ => None,
        }
    }
}

/// The one-byte command the app writes to
/// [`PAIRING_CONTROL_CHARACTERISTIC_UUID`].
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
#[repr(u8)]
pub enum PairingCommand {
    /// Refuse to start a fresh-pair attempt on the next SW1 press.
    Disarm = 0x00,
    /// Ask the dongle to resume its stored bond on this link.
    Resume = 0x01,
    /// Permit one fresh-pair attempt on the next SW1 press.
    Arm = 0x02,
}

impl PairingCommand {
    pub const fn as_byte(self) -> u8 {
        self as u8
    }

    pub const fn from_byte(byte: u8) -> Option<Self> {
        match byte {
            0x00 => Some(Self::Disarm),
            0x01 => Some(Self::Resume),
            0x02 => Some(Self::Arm),
            _ => None,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::{PairingCommand, PairingState};

    #[test]
    fn pairing_state_bytes_are_stable() {
        let states = [
            PairingState::Unbonded,
            PairingState::WindowOpen,
            PairingState::Bonded,
            PairingState::Resume,
            PairingState::Foreign,
            PairingState::PairedNoBond,
        ];
        for (index, state) in states.iter().enumerate() {
            let byte = u8::try_from(index).expect("six states fit a byte");
            assert_eq!(state.as_byte(), byte);
            assert_eq!(PairingState::from_byte(byte), Some(*state));
        }
        assert_eq!(PairingState::from_byte(0x06), None);
    }

    #[test]
    fn pairing_command_bytes_are_stable() {
        for (byte, command) in [
            (0x00, PairingCommand::Disarm),
            (0x01, PairingCommand::Resume),
            (0x02, PairingCommand::Arm),
        ] {
            assert_eq!(command.as_byte(), byte);
            assert_eq!(PairingCommand::from_byte(byte), Some(command));
        }
        assert_eq!(PairingCommand::from_byte(0x03), None);
    }
}
