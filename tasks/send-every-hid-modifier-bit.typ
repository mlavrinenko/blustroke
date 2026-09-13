#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Send every HID modifier bit",
  priority: 5,
  tags: ("proto", "android", "firmware"),
  status: done(2026, 9, 13),
)

== AS-IS

`Mods` allows Ctrl/Shift/Alt only (ALLOWED=0x07): the Gui bits and the
right-hand bits are a decode error. A profile therefore cannot switch host
layouts with Super+Space, and a layout table cannot reach level-3
characters, because AltGr is right Alt. The HID report byte carries all
eight bits; the limitation is ours.


== TO-BE

The modifier byte travels whole. Left and right Ctrl/Shift/Alt and both Gui
bits are expressible, so key-registry chords and the per-profile layout
switch chord can use them, and the de/fr/es tables can reach AltGr
characters. Firmware that predates the byte rejects the extra bits as a
framing error, so the app gates them behind the protocol version and warns
instead of sending.


== Plan

+ Widen `Mods` to the full HID byte in `proto/src/layout.rs` and the Kotlin
+ mirror, naming the eight bits and keeping the report bit order.
+ Update the golden vectors: add RAlt and Super chord entries and turn the
+ disallowed-modifier decode error into a decoded chord.
+ Bump `PROTOCOL_VERSION` and extend the app's compatibility gate so a chord
+ with a new bit on old firmware warns and is never sent.
+ Rebuild and flash the dongle; verify AltGr and Super+Space on the host.


== Progress

- 2026-09-13: `Mods` is the whole HID byte in Rust and Kotlin (`GUI`, `RCTRL`,
  `RSHIFT`, `RALT`, `RGUI` named; `from_bits` infallible), so
  `DecodeError::DisallowedModifiers` is gone. The golden vectors carry LGui,
  RCtrl, RShift, RAlt, RGui and an all-bits chord, and both suites agree.
  `PROTOCOL_VERSION` is 2, which the dongle's read-only `0x06` value follows
  from. The app gates a new bit behind `EXTENDED_MODIFIER_VERSION`: a v1 dongle
  gets a log line and no frame, from both `sendChord` and the phone-side plan.
  The key registry and command editors still offer the left-hand three
  (`CHORD_MODIFIER_MASK`); the layout-switch chord owns the wider picker.
- 2026-09-13: the dongle was put in DFU mode and `just flash`ed with the
  protocol-2 image, so the read-only version now reports 2.
- 2026-09-13: the host CLI grew `blustroke chord <mods> <key>` (one `0x05`
  frame, `--dry-run` to print it) so a chord can be exercised on a real host
  with no phone in the loop; the modifier list covers both hands and aliases
  (`ralt`/`altgr`, `gui`/`super`), the key is a US position, a named key or a
  hex usage. This is the verification tool the acceptance step needs.
- 2026-09-13: host verification hit the one-bond rule: the dongle stores a
  single bond and is only bondable while SW1 is held, so this host (Paired but
  not Bonded) has its writes disconnected with ATT `0x0e`, per the security
  model. Two paths remain: swap the bond (hold SW1 to clear, pair the host,
  then re-pair the phone) or prove AltGr through the phone once a layout table
  (de/fr/es) uses it. The app half is already pinned by
  `FrameTransportTest.a new modifier bit is refused by an old dongle`.

== Outcome

- `Mods` is the whole HID byte in Rust and Kotlin (`from_bits` infallible,
  `DecodeError::DisallowedModifiers` gone), `PROTOCOL_VERSION` is 2, and the
  golden vectors pin all eight bits including an all-bits chord. The app
  refuses a bit a v1 dongle cannot carry, from both `sendChord` and the
  phone-side plan.
- The dongle was DFU-flashed to protocol 2. The host CLI gained `blustroke
  chord <mods> <key>`, and `just dongle-bond` / `just dongle-chord-check` make
  the hardware check repeatable: the dongle emitted `KEY_RIGHTALT`+`KEY_Q` and
  `KEY_LEFTMETA`+`KEY_SPACE`, and `xkbcli how-to-type --layout de '@'` confirms
  that keycode 24 + level 3 (right Alt) is German `@`.
- The one-bond limit means the host check evicts the phone's bond; the phone
  re-pairs through the app. `docs/firmware.md` and `docs/development.md` say so.
- The key registry and command editors still offer the left-hand three; the
  layout-switch chord owns the wider picker.
- `just test`, `just android-test`, `just check` and `just fix-check` green.
- Commits 8b67d91, 87a1386, 5d841f9, 5071f91.

== Acceptance

+ Any modifier bit on a chord reaches the host in that HID report byte.
+ A new-bit chord against old firmware warns and is never sent.
+ The Rust and Kotlin golden-vector suites still agree.


== Non-goals

- Media keys or consumer controls.
- Reserving bits for future use.


== Files

- proto/src/layout.rs
- proto/src/frame.rs
- proto/src/lib.rs
- proto/testdata/vectors.txt
- android/proto/src/main/kotlin/com/blustroke/proto/Layout.kt
- android/app/src/main/java/com/blustroke/app/ProtocolCompatibility.kt


== Risks

- Until the dongle is reflashed a new-bit chord must never leave the phone;
- an old dongle would lose framing on one it cannot decode.

