//! Golden vectors shared with the Kotlin codec.
//!
//! `proto/testdata/vectors.txt` is read by this suite *and* by the Android
//! `:proto` module's JVM tests, so a change to the frame codec, the US layout
//! or the diff fails on whichever side stops matching the frozen bytes. The
//! file's shape is documented by its own comment header; parse it once here.

use proto::{
    DecodeError, EncodeError, Frame, Layout, MAX_FRAME_LEN, MAX_TEXT_LEN, Mods, Stroke,
    UnknownChar, UsEnglish, is_chord_key,
};

/// One non-comment vector line, split into its tab-separated fields.
struct Record {
    kind: String,
    fields: Vec<String>,
}

/// Parses the embedded vector file, dropping blank lines and comments.
fn records() -> Vec<Record> {
    include_str!("../testdata/vectors.txt")
        .lines()
        .filter(|line| !line.is_empty() && !line.starts_with('#'))
        .map(|line| {
            let mut fields = line.split('\t');
            let kind = fields.next().unwrap_or_default().to_owned();
            Record {
                kind,
                fields: fields.map(str::to_owned).collect(),
            }
        })
        .collect()
}

/// Returns a field, or `""` when the vector line omits it.
fn field(fields: &[String], index: usize) -> &str {
    fields.get(index).map_or("", String::as_str)
}

/// Decodes a lowercase hex string into bytes. Invalid digits decode to `0xff`.
fn hex_to_bytes(hex: &str) -> Vec<u8> {
    let digits: Vec<u8> = hex
        .bytes()
        .map(|byte| match byte {
            b'0'..=b'9' => byte - b'0',
            b'a'..=b'f' => byte - b'a' + 10,
            b'A'..=b'F' => byte - b'A' + 10,
            _ => u8::MAX,
        })
        .collect();
    digits
        .chunks_exact(2)
        .map(|pair| {
            let high = pair.first().copied().unwrap_or(0);
            let low = pair.get(1).copied().unwrap_or(0);
            (high << 4) | low
        })
        .collect()
}

/// Decodes a hex field known to hold UTF-8 text.
fn hex_to_string(hex: &str) -> String {
    String::from_utf8(hex_to_bytes(hex)).expect("vector string is valid UTF-8")
}

/// Decodes a hex field known to hold exactly one `char`.
fn hex_to_char(hex: &str) -> char {
    let text = hex_to_string(hex);
    let mut chars = text.chars();
    let character = chars.next().expect("vector char is non-empty");
    assert_eq!(chars.next(), None, "vector char {hex} is one character");
    character
}

/// Parses a `0x`-prefixed or bare hex byte.
fn parse_hex_u8(value: &str) -> u8 {
    u8::from_str_radix(value.trim_start_matches("0x"), 16).expect("vector holds a hex byte")
}

/// Builds the frame a `frame` vector names.
fn frame_from<'a>(kind: &str, text: &'a str) -> Frame<'a> {
    const UNIT_FRAMES: &[(&str, Frame<'static>)] = &[
        ("release_all", Frame::ReleaseAll),
        ("ping", Frame::Ping),
        ("reset", Frame::Reset),
    ];
    if kind == "text" {
        return Frame::Text(text);
    }
    UNIT_FRAMES
        .iter()
        .find(|(name, _)| *name == kind)
        .map_or_else(|| panic!("unknown frame kind: {kind}"), |(_, frame)| *frame)
}

/// A constructor for a decode error from its token argument.
type DecodeErrorFn = fn(&str) -> DecodeError;

/// Parses a decode-error token into the error it names.
fn decode_error(token: &str) -> DecodeError {
    const ERRORS: &[(&str, DecodeErrorFn)] = &[
        ("incomplete", |_| DecodeError::Incomplete),
        ("empty", |_| DecodeError::Empty),
        ("invalid_utf8", |_| DecodeError::InvalidUtf8),
        ("unexpected_payload", |_| DecodeError::UnexpectedPayload),
        ("too_large", |argument| {
            DecodeError::TooLarge(argument.parse().expect("too_large carries a length"))
        }),
        ("unknown_opcode", |argument| {
            DecodeError::UnknownOpcode(parse_hex_u8(argument))
        }),
        ("disallowed_modifiers", |argument| {
            DecodeError::DisallowedModifiers(parse_hex_u8(argument))
        }),
        ("disallowed_key", |argument| {
            DecodeError::DisallowedKey(parse_hex_u8(argument))
        }),
    ];
    let (name, argument) = token
        .split_once(':')
        .map_or((token, ""), |(name, argument)| (name, argument));
    ERRORS
        .iter()
        .find(|(candidate, _)| *candidate == name)
        .map_or_else(
            || panic!("unknown decode error token: {token}"),
            |(_, make)| make(argument),
        )
}

/// Parses an encode-error token into the error it names.
fn encode_error(token: &str) -> EncodeError {
    let mut parts = token.splitn(3, ':');
    let name = parts.next().unwrap_or_default();
    match name {
        "too_large" => EncodeError::TooLarge,
        "buffer_too_small" => {
            let needed = parts
                .next()
                .expect("needed is present")
                .parse()
                .expect("number");
            let got = parts
                .next()
                .expect("got is present")
                .parse()
                .expect("number");
            EncodeError::BufferTooSmall { needed, got }
        }
        other => panic!("unknown encode error token: {other}"),
    }
}

/// Parses a space-separated stroke spec (`BS`, `K<hex>`, `S<hex>`).
fn parse_strokes(spec: &str) -> Vec<Stroke> {
    spec.split_whitespace()
        .map(|token| {
            if token == "BS" {
                Stroke::backspace()
            } else if let Some(hex) = token.strip_prefix('K') {
                Stroke::Key {
                    scancode: parse_hex_u8(hex),
                    mods: Mods::NONE,
                }
            } else if let Some(hex) = token.strip_prefix('S') {
                Stroke::Key {
                    scancode: parse_hex_u8(hex),
                    mods: Mods::SHIFT,
                }
            } else {
                panic!("unknown stroke token: {token}")
            }
        })
        .collect()
}

#[test]
fn frame_vectors_encode_and_round_trip() {
    for record in records().iter().filter(|record| record.kind == "frame") {
        let kind = field(&record.fields, 0);
        let text = hex_to_string(field(&record.fields, 1));
        let encoded = hex_to_bytes(field(&record.fields, 2));
        let frame = frame_from(kind, &text);

        let mut out = vec![0_u8; encoded.len()];
        let written = frame.encode(&mut out).expect("vector buffer is exact");
        assert_eq!(out, encoded, "encoding {kind} {text:?}");
        assert_eq!(written, encoded.len());

        let (decoded, consumed) = Frame::decode(&encoded).expect("vector frame is valid");
        assert_eq!(decoded, frame);
        assert_eq!(consumed, encoded.len());
    }
}

#[test]
fn chord_vectors_encode_and_round_trip() {
    for record in records().iter().filter(|record| record.kind == "chord") {
        let bits = parse_hex_u8(field(&record.fields, 0));
        let mods = Mods::from_bits(bits).expect("vector modifier byte is allowed");
        let scancode = parse_hex_u8(field(&record.fields, 1));
        assert!(is_chord_key(scancode), "vector key is allowed");
        let encoded = hex_to_bytes(field(&record.fields, 2));
        let frame = Frame::Key { mods, scancode };

        let mut out = vec![0_u8; encoded.len()];
        assert_eq!(frame.encode(&mut out), Ok(encoded.len()));
        assert_eq!(out, encoded, "encoding chord {bits:#04x} {scancode:#04x}");

        let (decoded, consumed) = Frame::decode(&encoded).expect("vector chord is valid");
        assert_eq!(decoded, frame);
        assert_eq!(consumed, encoded.len());
    }
}

#[test]
fn version_vectors_encode_and_round_trip() {
    for record in records().iter().filter(|record| record.kind == "version") {
        let version: u8 = field(&record.fields, 0)
            .parse()
            .expect("version is a decimal byte");
        let encoded = hex_to_bytes(field(&record.fields, 1));
        let frame = Frame::Version(version);

        let mut out = vec![0_u8; encoded.len()];
        assert_eq!(frame.encode(&mut out), Ok(encoded.len()));
        assert_eq!(out, encoded, "encoding version {version}");
        assert_eq!(proto::version_bytes(version).as_slice(), encoded.as_slice());

        let (decoded, consumed) = Frame::decode(&encoded).expect("vector version is valid");
        assert_eq!(decoded, frame);
        assert_eq!(consumed, encoded.len());
    }
}

#[test]
fn frame_vectors_decode_from_a_longer_buffer() {
    for record in records()
        .iter()
        .filter(|record| record.kind == "decode_front")
    {
        let buffer = hex_to_bytes(field(&record.fields, 0));
        let kind = field(&record.fields, 1);
        let text = hex_to_string(field(&record.fields, 2));
        let consumed: usize = field(&record.fields, 3)
            .parse()
            .expect("consumed is a number");

        let (decoded, got) = Frame::decode(&buffer).expect("vector frame is valid");
        assert_eq!(decoded, frame_from(kind, &text));
        assert_eq!(got, consumed);
    }
}

#[test]
fn decode_error_vectors_match() {
    for record in records()
        .iter()
        .filter(|record| record.kind == "decode_err")
    {
        let buffer = hex_to_bytes(field(&record.fields, 0));
        let expected = decode_error(field(&record.fields, 1));
        assert_eq!(Frame::decode(&buffer), Err(expected), "decoding {buffer:?}");
    }
}

#[test]
fn encode_error_vectors_match() {
    for record in records()
        .iter()
        .filter(|record| record.kind == "encode_err")
    {
        let kind = field(&record.fields, 0);
        let text = hex_to_string(field(&record.fields, 1));
        let capacity: usize = field(&record.fields, 2)
            .parse()
            .expect("capacity is a number");
        let expected = encode_error(field(&record.fields, 3));

        let mut out = vec![0_u8; capacity];
        let frame = frame_from(kind, &text);
        assert_eq!(frame.encode(&mut out), Err(expected));
    }
}

#[test]
fn layout_key_vectors_match() {
    for record in records().iter().filter(|record| record.kind == "key") {
        let character = hex_to_char(field(&record.fields, 0));
        let scancode = parse_hex_u8(field(&record.fields, 1));
        let mods = if field(&record.fields, 2) == "1" {
            Mods::SHIFT
        } else {
            Mods::NONE
        };

        let strokes = UsEnglish
            .strokes_for(character)
            .expect("vector key is typable");
        assert_eq!(strokes.len(), 1, "{character:?} is one stroke");
        assert_eq!(
            strokes.iter().next().copied(),
            Some(Stroke::Key { scancode, mods }),
            "{character:?}"
        );
    }
}

#[test]
fn unknown_layout_vectors_match() {
    for record in records().iter().filter(|record| record.kind == "unknown") {
        let character = hex_to_char(field(&record.fields, 0));
        assert_eq!(
            UsEnglish.strokes_for(character),
            Err(UnknownChar { character })
        );
    }
}

#[test]
fn diff_vectors_match() {
    for record in records().iter().filter(|record| record.kind == "diff") {
        let old = hex_to_string(field(&record.fields, 0));
        let new = hex_to_string(field(&record.fields, 1));
        let expected = parse_strokes(field(&record.fields, 2));

        let mut emitted = Vec::new();
        proto::plan(&old, &new, &UsEnglish, |stroke| emitted.push(stroke)).expect("typable pair");
        assert_eq!(emitted, expected, "diff {old:?} -> {new:?}");
    }
}

#[test]
fn diff_error_vectors_emit_nothing() {
    for record in records().iter().filter(|record| record.kind == "diff_err") {
        let old = hex_to_string(field(&record.fields, 0));
        let new = hex_to_string(field(&record.fields, 1));
        let character = hex_to_char(field(&record.fields, 2));

        let mut emitted = 0;
        let result = proto::plan(&old, &new, &UsEnglish, |_| emitted += 1);
        assert_eq!(result, Err(UnknownChar { character }));
        assert_eq!(emitted, 0, "no stroke may precede the error");
    }
}

#[test]
fn maximum_text_round_trips() {
    let long = "a".repeat(MAX_TEXT_LEN);
    let mut out = vec![0_u8; MAX_FRAME_LEN + 2];
    let written = Frame::Text(&long)
        .encode(&mut out)
        .expect("buffer holds the maximum text");
    assert_eq!(written, 2 + MAX_FRAME_LEN);

    let (decoded, consumed) = Frame::decode(&out).expect("maximum frame is valid");
    assert_eq!(decoded, Frame::Text(&long));
    assert_eq!(consumed, 2 + MAX_FRAME_LEN);
}
