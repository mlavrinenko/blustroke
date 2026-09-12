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

/// Maximum number of bytes a frame may carry after the length field.
pub const MAX_FRAME_LEN: usize = 1024;

/// Largest text payload a single frame can carry.
pub const MAX_TEXT_LEN: usize = MAX_FRAME_LEN - 1;

const OPCODE_TEXT: u8 = 0x01;
const OPCODE_RELEASE_ALL: u8 = 0x02;
const OPCODE_PING: u8 = 0x03;
const OPCODE_RESET: u8 = 0x04;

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
}

impl<'a> Frame<'a> {
    /// Returns the number of bytes [`Self::encode`] writes.
    #[must_use]
    pub fn encoded_len(self) -> usize {
        match self {
            Self::Text(text) => 3 + text.len(),
            Self::ReleaseAll | Self::Ping | Self::Reset => 3,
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

        let (opcode_byte, payload) = body.split_at_mut(1);
        let (opcode, bytes): (u8, &[u8]) = match self {
            Self::Text(text) => (OPCODE_TEXT, text.as_bytes()),
            Self::ReleaseAll => (OPCODE_RELEASE_ALL, &[]),
            Self::Ping => (OPCODE_PING, &[]),
            Self::Reset => (OPCODE_RESET, &[]),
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
}
