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
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct Mods(u8);

impl Mods {
    /// No modifiers held.
    pub const NONE: Self = Self(0);

    /// Left Shift held.
    pub const SHIFT: Self = Self(0x02);

    /// Returns the raw modifier byte for a HID report.
    #[must_use]
    pub const fn bits(self) -> u8 {
        self.0
    }
}

/// HID usage ID of Backspace.
pub const BACKSPACE: u8 = 0x2a;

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

    fn key(character: char) -> Stroke {
        let strokes = UsEnglish
            .strokes_for(character)
            .expect("character should be typable");
        assert_eq!(strokes.len(), 1, "{character:?} should be one stroke");
        let stroke = strokes
            .iter()
            .next()
            .copied()
            .expect("sequence is non-empty");
        assert_eq!(strokes.iter().count(), 1);
        stroke
    }

    #[test]
    fn maps_letters_with_shift_for_uppercase() {
        assert_eq!(
            key('a'),
            Stroke::Key {
                scancode: 0x04,
                mods: Mods::NONE
            }
        );
        assert_eq!(
            key('A'),
            Stroke::Key {
                scancode: 0x04,
                mods: Mods::SHIFT
            }
        );
        assert_eq!(
            key('z'),
            Stroke::Key {
                scancode: 0x1d,
                mods: Mods::NONE
            }
        );
    }

    #[test]
    fn maps_digits_and_shifted_symbols() {
        assert_eq!(
            key('1'),
            Stroke::Key {
                scancode: 0x1e,
                mods: Mods::NONE
            }
        );
        assert_eq!(
            key('!'),
            Stroke::Key {
                scancode: 0x1e,
                mods: Mods::SHIFT
            }
        );
        assert_eq!(
            key(')'),
            Stroke::Key {
                scancode: 0x27,
                mods: Mods::SHIFT
            }
        );
    }

    #[test]
    fn maps_whitespace_and_control() {
        assert_eq!(
            key(' '),
            Stroke::Key {
                scancode: 0x2c,
                mods: Mods::NONE
            }
        );
        assert_eq!(
            key('\n'),
            Stroke::Key {
                scancode: 0x28,
                mods: Mods::NONE
            }
        );
        assert_eq!(
            key('\t'),
            Stroke::Key {
                scancode: 0x2b,
                mods: Mods::NONE
            }
        );
    }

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
    fn rejects_characters_outside_the_layout() {
        for character in ['é', 'Ё', '🦀'] {
            assert_eq!(
                UsEnglish.strokes_for(character),
                Err(UnknownChar { character })
            );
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
        assert_eq!(Mods::SHIFT.bits(), 0x02);
    }
}
