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
    use crate::layout::Mods;

    #[test]
    fn backspace_stroke_is_backspace() {
        assert_eq!(
            Stroke::backspace(),
            Stroke::Key {
                scancode: 0x2a,
                mods: Mods::NONE
            }
        );
    }
}
