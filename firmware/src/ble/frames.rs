//! Frame accumulation, the stroke queue it feeds, and the drain that turns each
//! text snapshot into HID strokes for the USB keyboard task.

use embassy_sync::blocking_mutex::raw::CriticalSectionRawMutex;
use embassy_sync::channel::{Channel, Receiver};
use embassy_time::Timer;
use proto::{DecodeError, Frame, MAX_FRAME_LEN, MAX_TEXT_LEN, Stroke, UsEnglish, plan};

/// Largest plan `proto::diff::plan` can emit: every old character backspaced
/// plus every new character typed, one stroke each on `UsEnglish`.
const MAX_PLAN_STROKES: usize = 2 * MAX_TEXT_LEN;

/// Bytes of an encoded frame plus its two-byte length prefix.
const FRAME_BUF_LEN: usize = MAX_FRAME_LEN + 2;

/// Commands waiting to be typed. Sized so one maximum plan fits without loss.
const STROKE_QUEUE: usize = MAX_PLAN_STROKES;

/// One item for the USB keyboard task. A release-all travels through the same
/// queue as the strokes, so it cannot overtake a plan already being typed and
/// a disconnect's safety release lands after the strokes it must follow.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub(crate) enum KeyboardCommand {
    /// Type one planned stroke.
    Stroke(Stroke),
    /// Write an all-zero boot report, releasing every key.
    ReleaseAll,
}

static STROKES: Channel<CriticalSectionRawMutex, KeyboardCommand, STROKE_QUEUE> = Channel::new();

/// The receiving half of the command queue, owned by the USB keyboard task.
pub(crate) type KeyboardReceiver =
    Receiver<'static, CriticalSectionRawMutex, KeyboardCommand, STROKE_QUEUE>;

pub(crate) fn keyboard_receiver() -> KeyboardReceiver {
    STROKES.receiver()
}

/// Accumulates `proto` frames written to the RX characteristic and turns each
/// text snapshot into HID strokes.
pub(super) struct FrameReceiver {
    buffer: heapless::Vec<u8, FRAME_BUF_LEN>,
    shadow: heapless::String<MAX_TEXT_LEN>,
    /// Set by a decoded `clear-bond` frame until the GATT task takes it.
    clear_bond: bool,
}

impl FrameReceiver {
    pub(super) fn new() -> Self {
        Self {
            buffer: heapless::Vec::new(),
            shadow: heapless::String::new(),
            clear_bond: false,
        }
    }

    /// Appends one ATT write payload. Returns false only if the payload
    /// cannot fit even an empty accumulation buffer.
    pub(super) fn append(&mut self, data: &[u8]) -> bool {
        if self.buffer.extend_from_slice(data).is_err() {
            self.buffer.clear();
            if self.buffer.extend_from_slice(data).is_err() {
                return false;
            }
        }
        true
    }

    /// Drains every complete frame the buffer now holds. Waits for the USB
    /// task to finish an earlier snapshot before planning the next one, so a
    /// plan never overruns the stroke queue.
    pub(super) async fn drain(&mut self) {
        loop {
            let (frame, consumed) = match Frame::decode(&self.buffer) {
                Ok(parsed) => parsed,
                Err(DecodeError::Incomplete) => break,
                Err(_) => {
                    self.buffer.clear();
                    break;
                }
            };
            match frame {
                Frame::Text(text) => {
                    while !STROKES.is_empty() {
                        Timer::after_millis(5).await;
                    }
                    type_snapshot(&mut self.shadow, text);
                }
                Frame::Reset => self.shadow.clear(),
                Frame::ReleaseAll => release_all().await,
                // The clear itself needs the stack and the flash store, which
                // live one layer up; GATT takes this flag after the drain.
                Frame::ClearBond => self.clear_bond = true,
                // Ping and a version arriving on the wire are both no-ops.
                Frame::Ping | Frame::Version(_) => {}
                // One allowlisted key or chord, queued behind any plan already
                // typing; the USB task presses, holds, then releases it.
                Frame::Key { mods, scancode } => {
                    STROKES
                        .send(KeyboardCommand::Stroke(Stroke::Key { scancode, mods }))
                        .await;
                }
            }
            self.buffer.drain(..consumed);
        }
    }

    /// Takes the `clear-bond` request decoded since the last call. The frame
    /// layer holds no stack or flash, so the GATT task owns the actual clear.
    pub(super) fn take_clear_bond(&mut self) -> bool {
        core::mem::take(&mut self.clear_bond)
    }
}

/// Plans `text` against the `shadow` snapshot and queues the strokes. The
/// shadow advances only when the whole tail was typable.
fn type_snapshot(shadow: &mut heapless::String<MAX_TEXT_LEN>, text: &str) {
    let planned = plan(shadow, text, &UsEnglish, |stroke| {
        let _ = STROKES.try_send(KeyboardCommand::Stroke(stroke));
    });
    if planned.is_ok() {
        shadow.clear();
        let _ = shadow.push_str(text);
    }
}

/// Queues a release-all. Awaiting room (rather than `try_send`) matters: a
/// full queue is exactly when a safety release must not be dropped, and the
/// USB task always drains it.
pub(super) async fn release_all() {
    STROKES.send(KeyboardCommand::ReleaseAll).await;
}
