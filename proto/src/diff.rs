//! The typing plan: minimal corrections from one text snapshot to the next.

use crate::layout::{Layout, Stroke, UnknownChar};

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
