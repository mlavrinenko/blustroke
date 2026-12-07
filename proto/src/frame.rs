//! Frame codec for the blustroke wire protocol.
//!
//! A frame is a two-byte little-endian length, a one-byte opcode, and an
//! opcode-specific payload. The length counts the opcode and payload but not
//! the length field itself, and never exceeds [`MAX_FRAME_LEN`]. Length
//! framing lets one logical frame span several GATT writes: the receiver
//! accumulates bytes and retries [`Frame::decode`] until it stops returning
//! [`DecodeError::Incomplete`].

use core::error::Error;
use core::fmt;
use core::str;

use crate::layout::{Mods, is_chord_scancode};

/// Maximum number of bytes a frame may carry after the length field.
pub const MAX_FRAME_LEN: usize = 1024;

/// Largest text payload a single frame can carry.
pub const MAX_TEXT_LEN: usize = MAX_FRAME_LEN - 1;

const OPCODE_TEXT: u8 = 0x01;
const OPCODE_RELEASE_ALL: u8 = 0x02;
const OPCODE_PING: u8 = 0x03;
const OPCODE_RESET: u8 = 0x04;
const OPCODE_KEY: u8 = 0x05;
const OPCODE_VERSION: u8 = 0x06;
const OPCODE_CLEAR_BOND: u8 = 0x07;

/// A decoded protocol frame.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Frame<'a> {
    /// A snapshot of the full text the phone wants typed, as UTF-8.
    Text(&'a str),
    /// Release every key the dongle is holding.
    ReleaseAll,
    /// A liveness no-op.
    Ping,
    /// Forget the shadow so the next text snapshot types from scratch.
    Reset,
    /// Press `scancode` while holding `mods`, or hold `mods` alone when
    /// `scancode` is `0x00`.
    Key {
        /// Modifier bits held for the chord.
        mods: Mods,
        /// HID usage ID `0x01..=0xFF`, except the modifier usages `0xE0..=0xE7`;
        /// `0x00` presses no key, for a modifier-only hotkey such as Alt+Shift.
        scancode: u8,
    },
    /// The dongle's protocol version, one byte.
    Version(u8),
    /// Forget the stored bond, exactly as the SW1 long press does.
    ClearBond,
}

impl<'a> Frame<'a> {
    /// Returns the number of bytes [`Self::encode`] writes.
    #[must_use]
    pub fn encoded_len(self) -> usize {
        match self {
            Self::Text(text) => 3 + text.len(),
            Self::Key { .. } => 5,
            Self::Version(_) => 4,
            Self::ReleaseAll | Self::Ping | Self::Reset | Self::ClearBond => 3,
        }
    }

    /// Encodes the frame into `out`.
    ///
    /// # Errors
    ///
    /// Returns [`EncodeError::TooLarge`] if a text payload exceeds
    /// [`MAX_TEXT_LEN`], and [`EncodeError::BufferTooSmall`] if `out` is
    /// shorter than [`Self::encoded_len`].
    pub fn encode(self, out: &mut [u8]) -> Result<usize, EncodeError> {
        if let Self::Text(text) = self {
            if text.len() > MAX_TEXT_LEN {
                return Err(EncodeError::TooLarge);
            }
        }

        let len = self.encoded_len();
        let Ok(payload_len) = u16::try_from(len - 2) else {
            return Err(EncodeError::TooLarge);
        };
        let Some(frame) = out.get_mut(..len) else {
            return Err(EncodeError::BufferTooSmall {
                needed: len,
                got: out.len(),
            });
        };

        let (header, body) = frame.split_at_mut(2);
        header.copy_from_slice(&payload_len.to_le_bytes());

        let key_payload = if let Self::Key { mods, scancode } = self {
            [mods.bits(), scancode]
        } else {
            [0, 0]
        };
        let version_payload = if let Self::Version(version) = self {
            [version]
        } else {
            [0]
        };
        let (opcode_byte, payload) = body.split_at_mut(1);
        let (opcode, bytes): (u8, &[u8]) = match self {
            Self::Text(text) => (OPCODE_TEXT, text.as_bytes()),
            Self::Key { .. } => (OPCODE_KEY, &key_payload),
            Self::Version(_) => (OPCODE_VERSION, &version_payload),
            Self::ReleaseAll => (OPCODE_RELEASE_ALL, &[]),
            Self::Ping => (OPCODE_PING, &[]),
            Self::Reset => (OPCODE_RESET, &[]),
            Self::ClearBond => (OPCODE_CLEAR_BOND, &[]),
        };
        opcode_byte.copy_from_slice(&[opcode]);
        payload.copy_from_slice(bytes);

        Ok(len)
    }

    /// Decodes one frame from the start of `buf`.
    ///
    /// Returns the frame and the number of bytes it consumed, so a stream can
    /// be drained by advancing the buffer by that much.
    ///
    /// # Errors
    ///
    /// Returns [`DecodeError::Incomplete`] when `buf` holds only part of a
    /// frame; call again after reading more bytes. Every other variant is a
    /// structural error that a caller must not skip, because the stream has
    /// lost its framing.
    pub fn decode(buf: &'a [u8]) -> Result<(Self, usize), DecodeError> {
        let Some((length_bytes, _)) = buf.split_first_chunk::<2>() else {
            return Err(DecodeError::Incomplete);
        };
        let payload_len = usize::from(u16::from_le_bytes(*length_bytes));
        if payload_len > MAX_FRAME_LEN {
            return Err(DecodeError::TooLarge(payload_len));
        }

        let frame_end = 2 + payload_len;
        let Some(payload) = buf.get(2..frame_end) else {
            return Err(DecodeError::Incomplete);
        };
        let Some((opcode, body)) = payload.split_first() else {
            return Err(DecodeError::Empty);
        };

        let frame = match *opcode {
            OPCODE_TEXT => {
                let text = str::from_utf8(body).map_err(|_| DecodeError::InvalidUtf8)?;
                Self::Text(text)
            }
            OPCODE_RELEASE_ALL => Self::unit(body, Self::ReleaseAll)?,
            OPCODE_PING => Self::unit(body, Self::Ping)?,
            OPCODE_RESET => Self::unit(body, Self::Reset)?,
            OPCODE_CLEAR_BOND => Self::unit(body, Self::ClearBond)?,
            OPCODE_KEY => {
                let (mods, scancode) = Self::chord(body)?;
                Self::Key { mods, scancode }
            }
            OPCODE_VERSION => Self::version(body)?,
            other => return Err(DecodeError::UnknownOpcode(other)),
        };

        Ok((frame, frame_end))
    }

    /// Returns a payload-less frame, or an error if `body` is not empty.
    fn unit(body: &[u8], frame: Self) -> Result<Self, DecodeError> {
        if body.is_empty() {
            Ok(frame)
        } else {
            Err(DecodeError::UnexpectedPayload)
        }
    }

    /// Decodes the two-byte chord payload, enforcing the structural key range.
    ///
    /// The modifier byte travels whole: every bit is a real HID modifier, so
    /// there is nothing to reject. A zero scancode is the boot report's "no
    /// key" slot, so a modifier-only hotkey decodes like any other chord.
    fn chord(body: &[u8]) -> Result<(Mods, u8), DecodeError> {
        let [mods_bits, scancode] = body else {
            return Err(DecodeError::UnexpectedPayload);
        };
        if !is_chord_scancode(*scancode) {
            return Err(DecodeError::DisallowedKey(*scancode));
        }
        Ok((Mods::from_bits(*mods_bits), *scancode))
    }

    /// Decodes the one-byte version payload.
    fn version(body: &[u8]) -> Result<Self, DecodeError> {
        match body {
            [version] => Ok(Self::Version(*version)),
            _ => Err(DecodeError::UnexpectedPayload),
        }
    }
}

/// The exact bytes [`Frame::Version`] encodes to, as a `const` array.
///
/// The firmware uses it as the fixed value of its read-only GATT version
/// characteristic, so the published bytes come from the same crate as the
/// codec. A golden vector and the `encode` test pin the two together.
#[must_use]
pub const fn version_bytes(version: u8) -> [u8; 4] {
    let length = 2_u16.to_le_bytes();
    [length[0], length[1], OPCODE_VERSION, version]
}

/// Errors from [`Frame::decode`].
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum DecodeError {
    /// `buf` ends before the whole frame is present; read more and retry.
    Incomplete,
    /// The length field is zero, so the frame has no opcode.
    Empty,
    /// The length field exceeds [`MAX_FRAME_LEN`].
    TooLarge(usize),
    /// The opcode is not one this protocol version defines.
    UnknownOpcode(u8),
    /// A text payload is not valid UTF-8.
    InvalidUtf8,
    /// A payload-less frame arrived with a payload.
    UnexpectedPayload,
    /// A chord names a modifier usage `0xE0..=0xE7`, which is a held bit, not a key.
    DisallowedKey(u8),
}

impl fmt::Display for DecodeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Incomplete => f.write_str("frame is incomplete"),
            Self::Empty => f.write_str("frame has no opcode"),
            Self::TooLarge(len) => write!(f, "frame length {len} exceeds {MAX_FRAME_LEN}"),
            Self::UnknownOpcode(opcode) => write!(f, "unknown opcode {opcode:#04x}"),
            Self::InvalidUtf8 => f.write_str("text payload is not valid UTF-8"),
            Self::UnexpectedPayload => f.write_str("frame carries an unexpected payload"),
            Self::DisallowedKey(scancode) => {
                write!(f, "key scancode {scancode:#04x} is not allowed")
            }
        }
    }
}

impl Error for DecodeError {}

/// Errors from [`Frame::encode`].
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum EncodeError {
    /// The text payload is longer than [`MAX_TEXT_LEN`].
    TooLarge,
    /// `out` is shorter than the encoded frame.
    BufferTooSmall {
        /// Bytes the frame needs.
        needed: usize,
        /// Bytes `out` actually has.
        got: usize,
    },
}

impl fmt::Display for EncodeError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::TooLarge => f.write_str("text payload is too large"),
            Self::BufferTooSmall { needed, got } => {
                write!(f, "output buffer holds {got} bytes, frame needs {needed}")
            }
        }
    }
}

impl Error for EncodeError {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rejects_oversized_text() {
        const LONG: [u8; MAX_TEXT_LEN + 1] = [b'a'; MAX_TEXT_LEN + 1];
        let long = str::from_utf8(&LONG).expect("ascii is valid UTF-8");
        let mut buf = [0_u8; MAX_FRAME_LEN + 2];
        assert_eq!(
            Frame::Text(long).encode(&mut buf),
            Err(EncodeError::TooLarge)
        );
    }

    #[test]
    fn renders_errors_for_humans() {
        use std::string::ToString;

        let decode_cases = [
            (DecodeError::Incomplete, "frame is incomplete"),
            (DecodeError::Empty, "frame has no opcode"),
            (
                DecodeError::TooLarge(2048),
                "frame length 2048 exceeds 1024",
            ),
            (DecodeError::UnknownOpcode(0xff), "unknown opcode 0xff"),
            (DecodeError::InvalidUtf8, "text payload is not valid UTF-8"),
            (
                DecodeError::UnexpectedPayload,
                "frame carries an unexpected payload",
            ),
            (
                DecodeError::DisallowedKey(0x04),
                "key scancode 0x04 is not allowed",
            ),
        ];
        for (error, expected) in decode_cases {
            assert_eq!(error.to_string(), expected);
        }

        assert_eq!(
            EncodeError::TooLarge.to_string(),
            "text payload is too large"
        );
        assert_eq!(
            EncodeError::BufferTooSmall { needed: 5, got: 2 }.to_string(),
            "output buffer holds 2 bytes, frame needs 5"
        );
    }

    #[test]
    fn a_chord_round_trips_at_opcode_five() {
        let frame = Frame::Key {
            mods: Mods::CTRL,
            scancode: crate::layout::ENTER,
        };
        let mut out = [0_u8; 5];
        assert_eq!(frame.encode(&mut out), Ok(5));
        assert_eq!(out, [0x03, 0x00, 0x05, 0x01, 0x28]);
        assert_eq!(Frame::decode(&out), Ok((frame, 5)));
    }

    #[test]
    fn a_version_round_trips_at_opcode_six() {
        let frame = Frame::Version(crate::PROTOCOL_VERSION);
        let mut out = [0_u8; 4];
        assert_eq!(frame.encode(&mut out), Ok(4));
        assert_eq!(out, [0x02, 0x00, 0x06, crate::PROTOCOL_VERSION]);
        assert_eq!(Frame::decode(&out), Ok((frame, 4)));
        assert_eq!(version_bytes(crate::PROTOCOL_VERSION), out);
    }

    #[test]
    fn a_clear_bond_round_trips_at_opcode_seven() {
        let frame = Frame::ClearBond;
        let mut out = [0_u8; 3];
        assert_eq!(frame.encode(&mut out), Ok(3));
        assert_eq!(out, [0x01, 0x00, 0x07]);
        assert_eq!(Frame::decode(&out), Ok((frame, 3)));
    }

    #[test]
    fn a_clear_bond_with_a_payload_is_refused() {
        assert_eq!(
            Frame::decode(&[0x02, 0x00, 0x07, 0x00]),
            Err(DecodeError::UnexpectedPayload)
        );
    }

    #[test]
    fn a_version_without_exactly_one_byte_is_refused() {
        assert_eq!(
            Frame::decode(&[0x01, 0x00, 0x06]),
            Err(DecodeError::UnexpectedPayload)
        );
        assert_eq!(
            Frame::decode(&[0x03, 0x00, 0x06, 0x01, 0x02]),
            Err(DecodeError::UnexpectedPayload)
        );
    }

    #[test]
    fn a_chord_with_a_disallowed_scancode_is_refused() {
        // 0xE0 is Left Ctrl on the modifier page, a held bit rather than a key.
        assert_eq!(
            Frame::decode(&[0x03, 0x00, 0x05, 0x00, 0xe0]),
            Err(DecodeError::DisallowedKey(0xe0))
        );
    }

    #[test]
    fn a_modifier_only_chord_round_trips() {
        // Alt+Shift has no final key: the boot report's zero scancode is the
        // "no key" slot, so the host sees the modifiers go down and up.
        let frame = Frame::Key {
            mods: Mods::from_bits(Mods::SHIFT.bits() | Mods::ALT.bits()),
            scancode: 0x00,
        };
        let mut out = [0_u8; 5];
        assert_eq!(frame.encode(&mut out), Ok(5));
        assert_eq!(out, [0x03, 0x00, 0x05, 0x06, 0x00]);
        assert_eq!(Frame::decode(&out), Ok((frame, 5)));
    }

    #[test]
    fn an_off_default_chord_key_round_trips() {
        // F5 (0x3E) is not a keybar default but the structural range accepts it.
        let frame = Frame::Key {
            mods: Mods::NONE,
            scancode: 0x3e,
        };
        let mut out = [0_u8; 5];
        assert_eq!(frame.encode(&mut out), Ok(5));
        assert_eq!(out, [0x03, 0x00, 0x05, 0x00, 0x3e]);
        assert_eq!(Frame::decode(&out), Ok((frame, 5)));
    }

    #[test]
    fn a_chord_with_any_modifier_bit_round_trips() {
        // Left Gui (Super) and Right Alt (AltGr) now travel like Ctrl.
        for mods in [Mods::GUI, Mods::RALT, Mods::RGUI, Mods::from_bits(0xff)] {
            let frame = Frame::Key {
                mods,
                scancode: crate::layout::ENTER,
            };
            let mut out = [0_u8; 5];
            assert_eq!(frame.encode(&mut out), Ok(5));
            assert_eq!(Frame::decode(&out), Ok((frame, 5)));
        }
    }
}
