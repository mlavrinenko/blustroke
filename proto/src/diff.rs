//! The typing plan: minimal corrections from one text snapshot to the next.
//!
//! The phone sends the whole transcript every time, so the dongle works out
//! the smallest correction: keep the longest common prefix, backspace the
//! rest, then type the new tail. Emitting through a callback keeps the module
//! allocation-free for the firmware, where the strokes go straight into the
//! USB HID queue.

use crate::layout::{Layout, Stroke, UnknownChar};

/// Lays out the correction from `old` to `new` in typing order.
///
/// `emit` receives each stroke once, in the order it must be pressed. The
/// whole new tail is validated against `layout` before the first call, so an
/// untypable character never leaves a half-typed plan.
///
/// # Errors
///
/// Returns [`UnknownChar`] when a character after the common prefix has no
/// stroke on `layout`; `emit` has not been called in that case.
pub fn plan<L, F>(old: &str, new: &str, layout: &L, mut emit: F) -> Result<(), UnknownChar>
where
    L: Layout,
    F: FnMut(Stroke),
{
    let common = common_prefix_len(old, new);

    // Validate the tail before emitting: a key press cannot be taken back, so
    // a failure must land before the first stroke.
    for character in new.chars().skip(common) {
        layout.strokes_for(character)?;
    }

    for _ in common..old.chars().count() {
        emit(Stroke::backspace());
    }
    for character in new.chars().skip(common) {
        let strokes = layout.strokes_for(character)?;
        for stroke in strokes.iter() {
            emit(*stroke);
        }
    }

    Ok(())
}

/// Number of leading `char`s `old` and `new` share.
fn common_prefix_len(old: &str, new: &str) -> usize {
    old.chars()
        .zip(new.chars())
        .take_while(|(a, b)| a == b)
        .count()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::layout::{Mods, UsEnglish};
    use std::vec;
    use std::vec::Vec;

    fn collect(old: &str, new: &str) -> Vec<Stroke> {
        let mut strokes = Vec::new();
        plan(old, new, &UsEnglish, |stroke| strokes.push(stroke)).expect("test pair is typable");
        strokes
    }

    fn key(scancode: u8) -> Stroke {
        Stroke::Key {
            scancode,
            mods: Mods::NONE,
        }
    }

    #[test]
    fn types_an_empty_old_snapshot() {
        assert_eq!(collect("", "hi"), vec![key(0x0b), key(0x0c)]);
    }

    #[test]
    fn appends_only_the_new_tail() {
        assert_eq!(
            collect("hello", "hello world"),
            vec![
                key(0x2c),
                key(0x1a),
                key(0x12),
                key(0x15),
                key(0x0f),
                key(0x07)
            ]
        );
    }

    #[test]
    fn corrects_a_revised_word() {
        assert_eq!(
            collect("hello", "help"),
            vec![Stroke::backspace(), Stroke::backspace(), key(0x13)]
        );
    }

    #[test]
    fn deletes_a_removed_suffix() {
        assert_eq!(
            collect("hello", "hel"),
            vec![Stroke::backspace(), Stroke::backspace()]
        );
    }

    #[test]
    fn deletes_everything_for_an_empty_snapshot() {
        assert_eq!(collect("ab", ""), vec![Stroke::backspace(); 2]);
    }

    #[test]
    fn identical_snapshots_produce_nothing() {
        assert!(collect("hello", "hello").is_empty());
    }

    #[test]
    fn counts_characters_not_bytes() {
        assert_eq!(collect("héllo", "hé"), vec![Stroke::backspace(); 3]);
    }

    #[test]
    fn backspace_stroke_is_backspace() {
        assert_eq!(Stroke::backspace(), key(0x2a));
    }

    #[test]
    fn rejects_an_untypable_tail_before_emitting() {
        let mut emitted = 0;
        let result = plan("hello", "hello é", &UsEnglish, |_| emitted += 1);
        assert_eq!(result, Err(UnknownChar { character: 'é' }));
        assert_eq!(emitted, 0, "no stroke may be emitted before the error");
    }
}
