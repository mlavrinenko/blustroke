#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Send key chords from the app",
  priority: 5,
  tags: ("proto", "firmware", "android"),
  status: done(2026, 9, 12)[0x05 chord shipped; hardware run pending],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + depends-on("finish-the-dictation-screen-and-pairing-help.typ"),
)

== AS-IS

- The wire protocol carries text only, and the dongle's layout maps characters
  to strokes. The phone cannot press Enter, Escape or a chord such as
  Ctrl+Enter, so it can fill a field but cannot submit it.


== TO-BE

- A frame can carry one key or chord, and the dongle presses and releases it
  promptly. The app exposes a Send control (and can submit on the final line),
  so a dictated message can be sent without touching the PC.


== Plan

+ Add an opcode, e.g. `0x05 Key`, carrying a HID scancode plus modifier bits;
  define it in the Rust `proto` crate and mirror it in the Kotlin codec.
+ Extend the golden corpus with key and chord vectors so both suites pin the
  byte layout.
+ Handle the frame in the firmware's HID task: press, a short hold, release all
  modifiers, and never leave a key held.
+ Add the Send control to the app and an optional "submit on endpoint" mode.


== Acceptance

+ Pressing Send submits the focused field on the host, and the modifier is
  released immediately afterwards.
+ A chord frame is pinned by the shared golden vectors on both sides.
+ `just check` and `just android-test` are green.


== Outcome

- Wire layout is `LL LL 05 MM SS` (length 3): `MM` allows left Ctrl `0x01`,
  Shift `0x02` and Alt `0x04` (`ALLOWED = 0x07`, Gui rejected); `SS` is
  allowlisted in `proto/src/layout.rs:is_chord_key` (Enter, Escape, Backspace,
  Tab, Home/End, PageUp/PageDown, Delete, arrows) and mirrored in Kotlin
  `Layout.kt:isChordKey`. Decode rejects with `DisallowedKey` /
  `DisallowedModifiers`; a wrong-length payload is `UnexpectedPayload`.
- Firmware types the chord through the shared `press_report`/`RELEASE_REPORT`,
  and a mid-chord disconnect still queues `ReleaseAll` behind the stroke.
- The temporary screen has Send Enter and Ctrl+Enter (submit), both through
  `FrameTransport`.
- Verified: Rust proto 13 unit + 10 golden tests, Kotlin `:proto:test` and
  `:app` JVM tests, `just check` / `android-test` / `deny` / `secrets-check`
  green, `just firmware` and `just firmware-release` build.
- Commits 3d82990, eaa92c2, 1d26220, 84bcddf.
- Pending hardware, the maintainer's step: flash the release image from DFU,
  then Send Enter and Ctrl+Enter against a focused host field.
- Finding filed: old firmware silently ignores `0x05`, so a stale dongle looks
  like a no-op; `negotiate-a-protocol-version-on-connect` tracks making that
  visible.


== Non-goals

- Arbitrary macro sequences or scripted typing; one chord at a time.
- Media keys or consumer-control pages.


== Files

- proto/
- firmware/src/
- android/
- Justfile


== Risks

- A general key-injection path widens what a compromised phone can do on the
  host; keep it to an explicit allowlist (Enter, Tab, Escape, Backspace,
  arrows) plus Ctrl/Shift/Alt, not the whole scancode space.
- The dongle must clear modifiers even if the link drops mid-chord, or the
  host sees Ctrl stuck.
