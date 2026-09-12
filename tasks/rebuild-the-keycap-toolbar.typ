#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild the keycap toolbar",
  priority: 7,
  tags: ("android", "ui", "proto"),
  status: done(2026, 9, 12)[toolbar rebuilt; Caps needs a reflash],
  links: related(
    "redesign-the-phone-app.typ",
  )[implements]
    + depends-on("rebuild-the-dictate-screen.typ"),
)

== AS-IS

- The key row is a set of plain buttons. There is no sticky modifier, no Caps
  badge, no edit mode and no information tooltip.

== TO-BE

- Keycaps Enter, Tab, Shift, Ctrl, Caps and an `i` as the last item of the
  scrollable row, so `i` sits off-screen when the bar is full and visible when
  it is not.
- Tapping a modifier applies it to the next key only; double-tapping locks it
  until tapped again. A one-shot modifier is a subtle highlight, a locked one
  carries a LOCKED tag.
- Caps is a host toggle: sending it flips Caps Lock on the PC, so it shows a
  durable CAPS ON badge and an explicit send-off action. The app cannot read
  host state, so the badge is a best-effort belief.
- Tapping `i` opens three lines: "Tap once: next key only." / "Double-tap:
  stays on." / "Hold this button to enter edit mode". Holding `i` enters edit
  mode with reorder, add and remove, and leaves through Done, the scrim,
  Escape, or another hold.

== Plan

+ Send through the existing `0x05` chord path, combining the sticky modifiers
+ with the next key; keep the atomic press-hold-release and the guaranteed
+ release on disconnect.
+ Add Caps Lock (`0x39`) to the allowlist in the Rust `proto` crate, mirror it
+ in the Kotlin codec and pin it with a golden vector; the firmware needs no
+ source change because it links the shared crate.
+ Put the modifier rules in a small state holder that unit tests can drive
+ without a device.

== Acceptance

+ Enter, Tab, Shift, Ctrl and Caps send the correct reports, and a locked
+ modifier survives one key.
+ Caps toggles and shows the badge.
+ Edit mode reorders and persists the visible keys.
+ The golden corpus and `just android-test` are green.


== Outcome

- Commits ce08a50 (Caps in the chord allowlist), ba5277e (state holder),
  8443c5f (toolbar).
- `ui/keys/KeybarState.kt`: immutable `KeybarState` with pure `tapModifier`
  (tap → ONCE, double tap inside 320 ms → LOCKED), `activeMods`/`chord`
  (folds the bits, spends ONCE, keeps LOCKED), `toggleCaps`/`clearCaps`, and
  the edit order `moveKey`/`addKey`/`removeKey`/`addableKeys` with
  `encodeKeyIds`/`decodeKeyIds`; `KeycapPrefs` persists the order. 17 JVM tests
  in `KeybarStateTest`, including "a locked modifier survives one key".
- Caps pin: `chord 00 39 0300050039` in `proto/testdata/vectors.txt`, checked by
  both the Rust and Kotlin suites.
- Verified on the Honor: the row renders Enter, Tab, Shift, Ctrl, Caps with `i`
  last; Enter and Tab sent through a live link; edit mode reorders and survives
  a force-stop; the Caps badge and send-off log the correct on/off; Shift
  double-tap shows LOCKED. The flashed image predates `0x39`, so Caps does
  nothing on the PC until the maintainer reflashes — only the encoding is
  proven on hardware today.


== Non-goals
- Arbitrary scancodes, macros or media keys.

== Files

- android/app/src/main/java/com/blustroke/app/ui/keys/
- proto/src/layout.rs
- android/proto/src/main/kotlin/com/blustroke/proto/Layout.kt
- proto/testdata/vectors.txt

== Risks

- Caps is host state the phone cannot read; be honest in the badge.
- The allowlist change is a protocol change; it needs a golden vector on both
  sides or the two codecs drift.
