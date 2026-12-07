use proto::Layout as _;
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

/// Sends one key chord — [`mods`] held while `scancode` is pressed — to the
/// dongle, which types it on the host.
///
/// This is the protocol's lowest-level tool: it sends exactly what the phone
/// sends for a planned stroke, so a key that needs `AltGr` (right Alt) or a
/// desktop shortcut that needs Gui can be checked on a real host with no phone
/// in the loop. With `dry_run`, prints the encoded frame instead of using the
/// radio.
///
/// # Errors
///
/// Returns [`AppError::Encode`] if the chord cannot be encoded, [`AppError::Ble`]
/// if no dongle answers, and [`AppError::Io`] if stdout fails.
pub fn chord(mods: proto::Mods, scancode: u8, dry_run: bool) -> Result<(), AppError> {
    let frame = EncodedFrame::new(proto::Frame::Key { mods, scancode })?;
    if dry_run {
        println!("{}", format_frame(frame.as_bytes()));
        return Ok(());
    }
    let mut transport = BleTransport::connect()?;
    send_to(&mut transport, frame.as_bytes())?;
    Ok(())
}

/// Parses a comma-separated modifier list for the CLI: `ctrl`, `rctrl`,
/// `shift`, `rshift`, `alt`, `ralt`/`altgr`, `gui`/`super`/`lgui`, `rgui`, or
/// `none`. Names are case-insensitive and combine with `,`.
///
/// # Errors
///
/// Returns a message naming the first unrecognised modifier.
pub fn parse_mods(text: &str) -> Result<proto::Mods, String> {
    let mut bits = 0_u8;
    for name in text.split(',') {
        let name = name.trim().to_ascii_lowercase();
        bits |= match name.as_str() {
            "none" | "" => 0,
            "ctrl" | "lctrl" => proto::Mods::CTRL.bits(),
            "rctrl" => proto::Mods::RCTRL.bits(),
            "shift" | "lshift" => proto::Mods::SHIFT.bits(),
            "rshift" => proto::Mods::RSHIFT.bits(),
            "alt" | "lalt" => proto::Mods::ALT.bits(),
            "ralt" | "altgr" => proto::Mods::RALT.bits(),
            "gui" | "super" | "lgui" | "cmd" | "win" => proto::Mods::GUI.bits(),
            "rgui" => proto::Mods::RGUI.bits(),
            other => return Err(format!("unknown modifier {other:?}")),
        };
    }
    Ok(proto::Mods::from_bits(bits))
}

/// Parses a single key for the CLI: a US letter or digit (`q`, `1`), a named
/// key (`enter`, `esc`, `tab`, `space`, `backspace`, `caps`, `home`, `end`,
/// `pageup`, `pagedown`, `delete`, `up`, `down`, `left`, `right`), `none` for
/// a modifier-only chord, or a raw HID usage in hex (`0x14`).
///
/// Letters and digits name physical keys by their US positions, so they mean
/// the same key under any host layout. A shifted US character is refused
/// rather than guessed: pass its HID usage instead.
///
/// # Errors
///
/// Returns a message naming the first unrecognised key.
pub fn parse_key(text: &str) -> Result<u8, String> {
    let name = text.trim().to_ascii_lowercase();
    if let Some(hex) = name.strip_prefix("0x") {
        let usage = u8::from_str_radix(hex, 16).map_err(|_| format!("bad HID usage {text:?}"))?;
        return if proto::is_chord_scancode(usage) {
            Ok(usage)
        } else {
            Err(format!("{usage:#04x} is not a chord key"))
        };
    }
    if name.len() == 1 {
        let character = name.chars().next().unwrap_or_default();
        let strokes = proto::UsEnglish
            .strokes_for(character)
            .map_err(|_| format!("{character:?} is not a US key"))?;
        return match strokes.iter().next() {
            Some(&proto::Stroke::Key { scancode, mods }) if mods == proto::Mods::NONE => {
                Ok(scancode)
            }
            _ => Err(format!(
                "{character:?} is a shifted key; give its HID usage in hex"
            )),
        };
    }
    let usage = match name.as_str() {
        "none" => 0x00,
        "enter" | "return" => proto::ENTER,
        "esc" | "escape" => proto::ESCAPE,
        "backspace" => proto::BACKSPACE,
        "tab" => proto::TAB,
        "space" => 0x2c,
        "caps" | "capslock" => proto::CAPS_LOCK,
        "home" => proto::HOME,
        "pageup" | "pgup" => proto::PAGE_UP,
        "delete" | "del" => proto::DELETE,
        "end" => proto::END,
        "pagedown" | "pgdn" => proto::PAGE_DOWN,
        "right" => proto::ARROW_RIGHT,
        "left" => proto::ARROW_LEFT,
        "down" => proto::ARROW_DOWN,
        "up" => proto::ARROW_UP,
        other => return Err(format!("unknown key {other:?}")),
    };
    Ok(usage)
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

    #[test]
    fn encodes_a_chord_frame_with_the_full_modifier_byte() {
        let frame = EncodedFrame::new(proto::Frame::Key {
            mods: proto::Mods::RALT,
            scancode: 0x14,
        })
        .expect("a chord encodes");
        assert_eq!(format_frame(frame.as_bytes()), "03 00 05 40 14");
    }

    #[test]
    fn parses_modifier_lists() {
        assert_eq!(parse_mods("none"), Ok(proto::Mods::NONE));
        assert_eq!(parse_mods(""), Ok(proto::Mods::NONE));
        assert_eq!(parse_mods("AltGr"), Ok(proto::Mods::RALT));
        assert_eq!(
            parse_mods("ctrl,shift"),
            Ok(proto::Mods::from_bits(
                proto::Mods::CTRL.bits() | proto::Mods::SHIFT.bits()
            ))
        );
        assert_eq!(
            parse_mods("super,rgui"),
            Ok(proto::Mods::from_bits(
                proto::Mods::GUI.bits() | proto::Mods::RGUI.bits()
            ))
        );
        assert!(parse_mods("hyper").is_err());
    }

    #[test]
    fn parses_keys_by_us_position_name_or_usage() {
        assert_eq!(parse_key("q"), Ok(0x14));
        assert_eq!(parse_key("Q"), Ok(0x14));
        assert_eq!(parse_key("1"), Ok(0x1e));
        assert_eq!(parse_key("enter"), Ok(proto::ENTER));
        assert_eq!(parse_key("PgDn"), Ok(proto::PAGE_DOWN));
        assert_eq!(parse_key("0x14"), Ok(0x14));
        assert_eq!(parse_key("none"), Ok(0x00));
        assert_eq!(parse_key("0x00"), Ok(0x00));
        assert_eq!(parse_key("0xE6"), Err("0xe6 is not a chord key".into()));
        assert!(parse_key("+").is_err());
        assert!(parse_key("0xzz").is_err());
        assert!(parse_key("hyper").is_err());
    }
}
