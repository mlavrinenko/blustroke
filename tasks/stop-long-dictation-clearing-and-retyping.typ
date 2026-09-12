#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Stop long dictation clearing and retyping",
  priority: 9,
  tags: ("android", "proto", "bug"),
  status: wip(
    2026,
    9,
    12,
  )[segment-based sending to stop the long-dictation loop],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 5]
    + depends-on("finish-the-dictation-screen-and-pairing-help.typ"),
)

== AS-IS

- Dictating more than about 1023 bytes makes the dongle backspace the whole
  line and retype it, over and over.
- Cause: `LinkSession.fit` (android/app FrameTransport.kt) cuts a snapshot over
  `MAX_TEXT_LEN` to its last 1023 bytes. The dongle diffs the new tail window
  against the old one (firmware/src/ble.rs:156), whose common prefix is ~0, so
  it backspaces the whole window and retypes it; as the window slides and the
  recognizer revises the partial, it oscillates. The shadow is one
  `heapless::String<MAX_TEXT_LEN>`, so a whole-transcript snapshot cannot fit
  one frame anyway.

== TO-BE

- Dictation of any length types monotonically. The only backspacing is within
  the current segment, when the recognizer revises it.
- A snapshot is never a tail window of a longer transcript.

== Plan

+ Make sending segment-based: `SherpaSession` exposes the display text
  (committed + partial) and the current segment (partial); the service sends the
  segment.
+ `LinkSession`: `start` and a new `commit` send `Reset`, which clears the
  dongle's shadow without touching the host text; `update` sends
  `Text(segment)`; delete the tail truncation. `DictationService` calls
  `commit` when the recognizer reports an endpoint.
+ Bound a segment so it cannot reach the frame limit: set the endpoint's
  maximum utterance length, and treat an oversized segment as a logged error
  rather than a silent truncation.
+ Keep the screen's transcript as committed + partial.
+ On a link drop, resend the current segment; the dongle's shadow survives a
  drop but not a reboot, so note that a mid-session dongle reset can duplicate
  the current segment.
+ Regression tests: a transcript growing well past `MAX_TEXT_LEN` never sends a
  snapshot that drops a previously sent prefix, and resets only at segment
  boundaries; then dictate several hundred words on the Honor.

== Acceptance

+ A long dictation types forward without a full clear; only the current
+ segment corrects itself.
+ Unit tests pin the segment behavior, and `just check` and `just android-test`
+ are green.
+ `android/README.md` records the segment limit and the reconnect caveat.

== Non-goals

- New opcodes; `Reset` and `Text` are enough.
- Editing or in-place correction of already committed text.

== Files

- android/app/
- android/README.md
- CHANGELOG.md

== Risks

- A single unbroken utterance with no endpoint can still exceed one frame;
  bound it with the endpoint config or split at a word boundary.
- A mid-session dongle reset loses the shadow, so the current segment may type
  twice; a later protocol version can carry a session id to detect it.
