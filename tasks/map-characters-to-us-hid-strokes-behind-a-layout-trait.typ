#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Map characters to US HID strokes behind a layout trait",
  priority: 8,
  tags: ("proto", "hid"),
  status: proposed(2026, 9, 11),
  links: depends-on("define-the-proto-frame-codec-and-golden-vectors.typ")
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 2],
)

== AS-IS

There is no mapping from text to key presses. HID scancodes are physical key
positions and the host's active layout decides the character, so this mapping
is the one genuinely per-layout piece of the protocol.


== TO-BE

`proto` exposes a `Layout` trait returning strokes for a char, a `Stroke`
enum with `Key { scancode, mods }` and `SwitchLayout(key)`, and a US-English
implementation covering printable ASCII plus newline and tab. Characters the
layout cannot type return a typed `UnknownChar`, never a silent drop.


== Plan

+ Define the trait, the modifier bitflags and `Stroke` in a new module.
+ Build the US table from HID Usage Tables (keyboard page 0x07), covering
  unshifted letters/digits/symbols, shifted symbols, space, newline, tab.
+ Test each class and the unmapped path (e.g. a Cyrillic char, an emoji).
+ `cargo build -p proto --target thumbv7em-none-eabi`, `just fix-check`.


== Acceptance

+ Every printable ASCII char maps to a stroke sequence that reproduces it
  under the US layout, verified by a table-driven test.
+ Unmapped chars return `UnknownChar`; a test pins that.
+ `just fix-check` is green and the crate still builds for the firmware.


== Non-goals

- Other layouts; the trait exists so they are additive.
- Dead keys and compose sequences; v1 types raw characters only.


== Files

- proto/src/layout.rs
- proto/src/lib.rs


== Risks

- A wrong scancode is invisible in unit tests and shows up as a wrong
  character on the host: cross-check against the HID usage tables and the
  usbd-hid keyboard constants, and re-verify on hardware in phase 3.
- Shift handling differs for keys that are not in the shifted-symbol rows
  (e.g. `!` vs `1`); one table entry per character avoids that class of bug.

