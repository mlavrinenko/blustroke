#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Send key chords from the app",
  priority: 5,
  tags: ("proto", "firmware", "android"),
  status: proposed(2026, 9, 12),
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
