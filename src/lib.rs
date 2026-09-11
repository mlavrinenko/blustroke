use thiserror::Error;

pub mod ble;

use ble::BleTransport;

/// Errors that can occur in this library.
#[derive(Debug, Error)]
pub enum AppError {
    /// An I/O operation failed.
    #[error("i/o error: {0}")]
    Io(#[from] std::io::Error),
    /// The text could not be encoded into a frame.
    #[error("frame error: {0}")]
    Encode(#[from] proto::EncodeError),
    /// The dongle could not be reached or written to.
    #[error(transparent)]
    Ble(#[from] ble::BleError),
}

/// A frame encoded into a fixed inline buffer.
struct EncodedFrame {
    buffer: [u8; proto::MAX_FRAME_LEN + 2],
    len: usize,
}

impl EncodedFrame {
    fn new(frame: proto::Frame<'_>) -> Result<Self, proto::EncodeError> {
        let mut buffer = [0_u8; proto::MAX_FRAME_LEN + 2];
        let len = frame.encode(&mut buffer)?;
        Ok(Self { buffer, len })
    }

    fn as_bytes(&self) -> &[u8] {
        self.buffer.get(..self.len).unwrap_or_default()
    }
}

/// Starts a typing session on the dongle with a reset frame, then sends each
/// text in `texts` as a text-snapshot frame, in order.
///
/// The reset clears the dongle's shadow, so the same snapshot sent twice types
/// twice instead of being a no-op. Each later snapshot is a correction of the
/// previous one: append, replace and delete all land as the last snapshot.
///
/// With `dry_run`, prints the encoded bytes instead of using the radio.
///
/// # Errors
///
/// Returns [`AppError::Encode`] if a text exceeds [`proto::MAX_TEXT_LEN`],
/// [`AppError::Ble`] if no dongle answers, and [`AppError::Io`] if stdout
/// fails.
pub fn type_text(texts: &[String], dry_run: bool) -> Result<(), AppError> {
    let reset = EncodedFrame::new(proto::Frame::Reset)?;
    let snapshots = texts
        .iter()
        .map(|text| EncodedFrame::new(proto::Frame::Text(text)))
        .collect::<Result<Vec<_>, _>>()?;
    if dry_run {
        println!("{}", format_frame(reset.as_bytes()));
        for snapshot in &snapshots {
            println!("{}", format_frame(snapshot.as_bytes()));
        }
        return Ok(());
    }
    let mut transport = BleTransport::connect()?;
    send_to(&mut transport, reset.as_bytes())?;
    for snapshot in &snapshots {
        send_to(&mut transport, snapshot.as_bytes())?;
    }
    Ok(())
}

/// Writes a frame through any transport; the seam a fake replaces.
fn send_to<T: ble::Transport>(transport: &mut T, frame: &[u8]) -> Result<(), AppError> {
    transport.write(frame)?;
    Ok(())
}

/// Formats frame bytes as space-separated lowercase hex.
fn format_frame(frame: &[u8]) -> String {
    frame
        .iter()
        .map(|byte| format!("{byte:02x}"))
        .collect::<Vec<_>>()
        .join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_and_formats_a_text_frame() {
        let frame = EncodedFrame::new(proto::Frame::Text("hello")).expect("short text encodes");
        assert_eq!(format_frame(frame.as_bytes()), "06 00 01 68 65 6c 6c 6f");
    }

    #[test]
    fn encodes_and_formats_a_reset_frame() {
        let frame = EncodedFrame::new(proto::Frame::Reset).expect("reset encodes");
        assert_eq!(format_frame(frame.as_bytes()), "01 00 04");
    }

    #[test]
    fn rejects_text_over_the_frame_limit() {
        const LONG: [u8; proto::MAX_TEXT_LEN + 1] = [b'a'; proto::MAX_TEXT_LEN + 1];
        let long = std::str::from_utf8(&LONG).expect("ascii is valid UTF-8");
        assert!(EncodedFrame::new(proto::Frame::Text(long)).is_err());
    }

    #[derive(Default)]
    struct FakeTransport {
        written: Vec<u8>,
    }

    impl ble::Transport for FakeTransport {
        fn write(&mut self, frame: &[u8]) -> Result<(), ble::BleError> {
            self.written.extend_from_slice(frame);
            Ok(())
        }
    }

    #[test]
    fn sends_reset_then_text_through_the_transport() {
        let reset = EncodedFrame::new(proto::Frame::Reset).expect("reset encodes");
        let text = EncodedFrame::new(proto::Frame::Text("hi")).expect("short text encodes");
        let mut fake = FakeTransport::default();
        send_to(&mut fake, reset.as_bytes()).expect("fake never fails");
        send_to(&mut fake, text.as_bytes()).expect("fake never fails");
        assert_eq!(
            fake.written,
            vec![0x01, 0x00, 0x04, 0x03, 0x00, 0x01, b'h', b'i']
        );
    }
}
