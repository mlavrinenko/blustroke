//! Keyboard layouts: how a character becomes HID strokes.
//!
//! HID scancodes are physical key positions, so the *host's* active layout
//! decides which character a stroke produces. A [`Layout`] owns that mapping
//! for one host layout; v1 ships [`UsEnglish`] only. A character the layout
//! cannot type is an error ([`UnknownChar`]), never a silent drop, because the
//! typing plan must be able to refuse rather than type something else.

use core::error::Error;
use core::fmt;

/// Maximum strokes one character can expand to.
///
/// One for every key in [`UsEnglish`]; the room is for layouts where a
/// character is a dead key plus a base, or a layout switch plus a key.
pub const MAX_STROKES_PER_CHAR: usize = 4;

/// The HID keyboard modifier byte, as held bits.
///
/// The whole byte is the wire format: a boot report puts it first, and each bit
/// names one held key — left and right Ctrl, Shift and Alt (`AltGr` is right
/// Alt), and both Gui keys. No bit is reserved, so every byte value is valid.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Mods(u8);

impl Mods {
    /// No modifiers held.
    pub const NONE: Self = Self(0);

    /// Left Ctrl held.
    pub const CTRL: Self = Self(0x01);

    /// Left Shift held.
    pub const SHIFT: Self = Self(0x02);

    /// Left Alt held.
    pub const ALT: Self = Self(0x04);

    /// Left Gui held — Super on Linux, Windows on Windows, Command on macOS.
    pub const GUI: Self = Self(0x08);

    /// Right Ctrl held.
    pub const RCTRL: Self = Self(0x10);

    /// Right Shift held.
    pub const RSHIFT: Self = Self(0x20);

    /// Right Alt held; `AltGr` on the layouts that put level 3 there.
    pub const RALT: Self = Self(0x40);

    /// Right Gui held.
    pub const RGUI: Self = Self(0x80);

    /// Returns the raw modifier byte for a HID report.
    #[must_use]
    pub const fn bits(self) -> u8 {
        self.0
    }

    /// Builds `Mods` from a raw HID modifier byte.
    ///
    /// Every value is valid — the field *is* the report's modifier byte — so
    /// there is no bit to reject.
    #[must_use]
    pub const fn from_bits(bits: u8) -> Self {
        Self(bits)
    }
}

/// HID usage ID of Enter.
pub const ENTER: u8 = 0x28;

/// HID usage ID of Escape.
pub const ESCAPE: u8 = 0x29;

/// HID usage ID of Backspace.
pub const BACKSPACE: u8 = 0x2a;

/// HID usage ID of Tab.
pub const TAB: u8 = 0x2b;

/// HID usage ID of Caps Lock.
///
/// Caps Lock is a toggle on the host, not a held modifier: a chord that presses
/// it flips the host's Caps Lock state, and the phone cannot read that state
/// back.
pub const CAPS_LOCK: u8 = 0x39;

/// HID usage ID of Home.
pub const HOME: u8 = 0x4a;

/// HID usage ID of Page Up.
pub const PAGE_UP: u8 = 0x4b;

/// HID usage ID of Delete.
pub const DELETE: u8 = 0x4c;

/// HID usage ID of End.
pub const END: u8 = 0x4d;

/// HID usage ID of Page Down.
pub const PAGE_DOWN: u8 = 0x4e;

/// HID usage ID of the Right Arrow.
pub const ARROW_RIGHT: u8 = 0x4f;

/// HID usage ID of the Left Arrow.
pub const ARROW_LEFT: u8 = 0x50;

/// HID usage ID of the Down Arrow.
pub const ARROW_DOWN: u8 = 0x51;

/// HID usage ID of the Up Arrow.
pub const ARROW_UP: u8 = 0x52;

/// First HID modifier usage ID (Left Ctrl).
///
/// The eight modifier usages `0xE0..=0xE7` are held bits, not keys, and never
/// travel as the scancode of a chord.
pub const MODIFIER_USAGE_FIRST: u8 = 0xe0;

/// Last HID modifier usage ID (Right Gui).
pub const MODIFIER_USAGE_LAST: u8 = 0xe7;

/// The keys the keybar offers before any user entry, for the UI's grouping.
pub const DEFAULT_CHORD_KEYS: [u8; 14] = [
    ENTER,
    ESCAPE,
    BACKSPACE,
    TAB,
    CAPS_LOCK,
    HOME,
    PAGE_UP,
    DELETE,
    END,
    PAGE_DOWN,
    ARROW_RIGHT,
    ARROW_LEFT,
    ARROW_DOWN,
    ARROW_UP,
];

/// Whether `scancode` is structurally valid as a standalone chord key.
///
/// Any keyboard-page usage `0x01..=0xFF` works except the modifier usages
/// `0xE0..=0xE7`. The fixed allowlist is gone: the app keeps the user inside
/// their own registry, and a host that does not know a usage simply ignores
/// it, so a reserved usage is harmless.
#[must_use]
pub const fn is_chord_key(scancode: u8) -> bool {
    scancode != 0x00 && !(scancode >= MODIFIER_USAGE_FIRST && scancode <= MODIFIER_USAGE_LAST)
}

/// Whether `scancode` may travel as the final key of a chord frame.
///
/// `0x00` is the boot report's "no key" slot: a chord with no key is a
/// modifier-only hotkey such as Alt+Shift, which the host sees as the
/// modifiers going down and up. Every other usage follows [`is_chord_key`].
#[must_use]
pub const fn is_chord_scancode(scancode: u8) -> bool {
    scancode == 0x00 || is_chord_key(scancode)
}

/// The 8-byte boot-keyboard report that holds `mods` and presses `scancode`.
#[must_use]
pub const fn press_report(mods: Mods, scancode: u8) -> [u8; 8] {
    [mods.bits(), 0, scancode, 0, 0, 0, 0, 0]
}

/// The all-zero boot report: every key and modifier released.
pub const RELEASE_REPORT: [u8; 8] = [0; 8];

/// One HID action in a typing sequence.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Stroke {
    /// Press a scancode while holding `mods`.
    Key {
        /// HID usage ID from the keyboard page (0x07).
        scancode: u8,
        /// Modifiers held for this stroke.
        mods: Mods,
    },
    /// Switch the host keyboard layout through a hotkey.
    SwitchLayout {
        /// HID usage ID of the hotkey's final key.
        scancode: u8,
        /// Modifiers held for the hotkey.
        mods: Mods,
    },
}

impl Stroke {
    /// The Backspace key, pressed alone.
    #[must_use]
    pub const fn backspace() -> Self {
        Self::Key {
            scancode: BACKSPACE,
            mods: Mods::NONE,
        }
    }
}

/// A short, inline sequence of strokes.
#[derive(Clone, Copy, Debug, Default, Eq, PartialEq)]
pub struct Strokes {
    slots: [Option<Stroke>; MAX_STROKES_PER_CHAR],
    len: u8,
}

impl Strokes {
    /// Creates an empty sequence.
    #[must_use]
    pub const fn new() -> Self {
        Self {
            slots: [None; MAX_STROKES_PER_CHAR],
            len: 0,
        }
    }

    /// Appends a stroke, ignoring it once the sequence is full.
    fn push(&mut self, stroke: Stroke) {
        if let Some(slot) = self.slots.get_mut(usize::from(self.len)) {
            *slot = Some(stroke);
            self.len += 1;
        }
    }

    /// Iterates the strokes in typing order.
    pub fn iter(&self) -> impl Iterator<Item = &Stroke> {
        self.slots.iter().take(usize::from(self.len)).flatten()
    }

    /// Returns the number of strokes.
    #[must_use]
    pub fn len(&self) -> usize {
        usize::from(self.len)
    }

    /// Returns whether the sequence has no strokes.
    #[must_use]
    pub fn is_empty(&self) -> bool {
        self.len == 0
    }
}

/// A character the layout cannot type.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct UnknownChar {
    /// The offending character.
    pub character: char,
}

impl fmt::Display for UnknownChar {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "no stroke mapping for {:?}", self.character)
    }
}

impl Error for UnknownChar {}

/// A mapping from characters to the strokes that type them.
pub trait Layout {
    /// Returns the strokes that type `character`, in order.
    ///
    /// # Errors
    ///
    /// Returns [`UnknownChar`] when this layout cannot type the character.
    fn strokes_for(&self, character: char) -> Result<Strokes, UnknownChar>;
}

/// The US-English QWERTY layout.
#[derive(Clone, Copy, Debug, Default)]
pub struct UsEnglish;

impl Layout for UsEnglish {
    fn strokes_for(&self, character: char) -> Result<Strokes, UnknownChar> {
        let (scancode, mods) = mapping(character).ok_or(UnknownChar { character })?;
        let mut strokes = Strokes::new();
        strokes.push(Stroke::Key { scancode, mods });
        Ok(strokes)
    }
}

/// Looks up the US stroke for a character.
///
/// The table is the layout: a new layout is a new table, and the tests pin the
/// rows that matter rather than re-deriving them from arithmetic.
fn mapping(character: char) -> Option<(u8, Mods)> {
    US_TABLE
        .iter()
        .find(|entry| entry.0 == character)
        .map(|entry| (entry.1, if entry.2 { Mods::SHIFT } else { Mods::NONE }))
}

/// `(character, scancode, shifted)` for every character `UsEnglish` can type.
static US_TABLE: &[(char, u8, bool)] = &[
    // Letters, unshifted then shifted.
    ('a', 0x04, false),
    ('b', 0x05, false),
    ('c', 0x06, false),
    ('d', 0x07, false),
    ('e', 0x08, false),
    ('f', 0x09, false),
    ('g', 0x0a, false),
    ('h', 0x0b, false),
    ('i', 0x0c, false),
    ('j', 0x0d, false),
    ('k', 0x0e, false),
    ('l', 0x0f, false),
    ('m', 0x10, false),
    ('n', 0x11, false),
    ('o', 0x12, false),
    ('p', 0x13, false),
    ('q', 0x14, false),
    ('r', 0x15, false),
    ('s', 0x16, false),
    ('t', 0x17, false),
    ('u', 0x18, false),
    ('v', 0x19, false),
    ('w', 0x1a, false),
    ('x', 0x1b, false),
    ('y', 0x1c, false),
    ('z', 0x1d, false),
    ('A', 0x04, true),
    ('B', 0x05, true),
    ('C', 0x06, true),
    ('D', 0x07, true),
    ('E', 0x08, true),
    ('F', 0x09, true),
    ('G', 0x0a, true),
    ('H', 0x0b, true),
    ('I', 0x0c, true),
    ('J', 0x0d, true),
    ('K', 0x0e, true),
    ('L', 0x0f, true),
    ('M', 0x10, true),
    ('N', 0x11, true),
    ('O', 0x12, true),
    ('P', 0x13, true),
    ('Q', 0x14, true),
    ('R', 0x15, true),
    ('S', 0x16, true),
    ('T', 0x17, true),
    ('U', 0x18, true),
    ('V', 0x19, true),
    ('W', 0x1a, true),
    ('X', 0x1b, true),
    ('Y', 0x1c, true),
    ('Z', 0x1d, true),
    // Digits and their shifted symbols.
    ('1', 0x1e, false),
    ('2', 0x1f, false),
    ('3', 0x20, false),
    ('4', 0x21, false),
    ('5', 0x22, false),
    ('6', 0x23, false),
    ('7', 0x24, false),
    ('8', 0x25, false),
    ('9', 0x26, false),
    ('0', 0x27, false),
    ('!', 0x1e, true),
    ('@', 0x1f, true),
    ('#', 0x20, true),
    ('$', 0x21, true),
    ('%', 0x22, true),
    ('^', 0x23, true),
    ('&', 0x24, true),
    ('*', 0x25, true),
    ('(', 0x26, true),
    (')', 0x27, true),
    // Whitespace and control.
    ('\n', 0x28, false),
    ('\t', 0x2b, false),
    (' ', 0x2c, false),
    // Punctuation, unshifted and shifted.
    ('-', 0x2d, false),
    ('_', 0x2d, true),
    ('=', 0x2e, false),
    ('+', 0x2e, true),
    ('[', 0x2f, false),
    ('{', 0x2f, true),
    (']', 0x30, false),
    ('}', 0x30, true),
    ('\\', 0x31, false),
    ('|', 0x31, true),
    (';', 0x33, false),
    (':', 0x33, true),
    ('\'', 0x34, false),
    ('"', 0x34, true),
    ('`', 0x35, false),
    ('~', 0x35, true),
    (',', 0x36, false),
    ('<', 0x36, true),
    ('.', 0x37, false),
    ('>', 0x37, true),
    ('/', 0x38, false),
    ('?', 0x38, true),
];

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_every_printable_ascii_character() {
        for character in ' '..='~' {
            let strokes = UsEnglish
                .strokes_for(character)
                .expect("printable ASCII should be typable");
            assert_eq!(strokes.len(), 1, "{character:?}");
        }
    }

    #[test]
    fn unknown_char_renders_for_humans() {
        use std::string::ToString;

        assert_eq!(
            UnknownChar { character: 'é' }.to_string(),
            "no stroke mapping for 'é'"
        );
    }

    #[test]
    fn strokes_start_empty_and_report_length() {
        let empty = Strokes::new();
        assert!(empty.is_empty());
        assert_eq!(empty.len(), 0);
        assert_eq!(empty.iter().count(), 0);

        let single = UsEnglish.strokes_for('x').expect("x is typable");
        assert!(!single.is_empty());
        assert_eq!(single.len(), 1);
    }

    #[test]
    fn mods_expose_their_report_bits() {
        assert_eq!(Mods::NONE.bits(), 0x00);
        assert_eq!(Mods::CTRL.bits(), 0x01);
        assert_eq!(Mods::SHIFT.bits(), 0x02);
        assert_eq!(Mods::ALT.bits(), 0x04);
        assert_eq!(Mods::GUI.bits(), 0x08);
        assert_eq!(Mods::RCTRL.bits(), 0x10);
        assert_eq!(Mods::RSHIFT.bits(), 0x20);
        assert_eq!(Mods::RALT.bits(), 0x40);
        assert_eq!(Mods::RGUI.bits(), 0x80);
    }

    #[test]
    fn every_modifier_byte_round_trips() {
        for bits in [
            0x00, 0x01, 0x02, 0x04, 0x07, 0x08, 0x10, 0x20, 0x40, 0x80, 0xff,
        ] {
            assert_eq!(Mods::from_bits(bits).bits(), bits, "{bits:#04x}");
        }
    }

    #[test]
    fn chord_keys_are_structurally_valid() {
        for scancode in DEFAULT_CHORD_KEYS {
            assert!(is_chord_key(scancode), "default {scancode:#04x}");
        }
        for scancode in [0x04, 0x1e, 0x3a, 0x3e, 0x58, 0xff] {
            assert!(is_chord_key(scancode), "off-default {scancode:#04x}");
        }
        for scancode in [0x00, 0xe0, 0xe3, 0xe7] {
            assert!(!is_chord_key(scancode), "reserved {scancode:#04x}");
        }
    }

    #[test]
    fn a_chord_frame_may_carry_no_key() {
        assert!(is_chord_scancode(0x00), "a modifier-only chord has no key");
        assert!(is_chord_scancode(ENTER));
        assert!(!is_chord_scancode(0xe0), "a modifier usage is not a key");
    }

    #[test]
    fn a_chord_presses_the_modifier_then_releases_it() {
        let press = press_report(Mods::CTRL, ENTER);
        assert_eq!(press, [0x01, 0, ENTER, 0, 0, 0, 0, 0]);
        assert_ne!(press[0], 0, "the chord holds its modifier");
        assert!(
            RELEASE_REPORT.iter().all(|byte| *byte == 0),
            "the release report holds nothing"
        );
    }
}
