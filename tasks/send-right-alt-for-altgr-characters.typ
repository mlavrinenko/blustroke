#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Send right Alt for AltGr characters",
  priority: 5,
  tags: ("proto", "android"),
  status: proposed(2026, 9, 13),
)

== AS-IS

`Mods::ALLOWED` is Ctrl, Shift and left Alt only, and the frame decoder
rejects a key frame whose modifier byte sets any other bit. Every character a
layout reaches only through AltGr (the third level: German `@`, French `#`,
Polish letters, and the whole level-three set of most non-US layouts) is
therefore untypeable, and the layout generator cannot offer it.


== TO-BE

A declared AltGr bit (right Alt, HID 0x40) travels through `Mods`, so a
stroke can hold it and the dongle writes it into the boot report's modifier
byte. The Gui bits stay out of chords. An old firmware that predates the bit
is refused gracefully: the app warns instead of sending strokes it knows will
be dropped.


== Plan

+ Add the right-Alt bit to `Mods` in Rust and Kotlin, extend ALLOWED and the
+ tests, and keep the shared vectors honest about the new accept case.
+ Bump the protocol version, and gate the AltGr path in the app on the
+ firmware's reported version, warning once when it is too old.
+ Device check: a German profile types @ and a French one types a level-three
+ character on a Linux host.


== Acceptance

+ A stroke with right Alt reaches the host as a right-Alt chord.
+ Old firmware is detected and warned about before a char is dropped.
+ Rust and Kotlin codecs and the golden vectors agree.


== Non-goals

- none

== Files

- proto/src/layout.rs
- proto/src/frame.rs
- proto/testdata/vectors.txt
- android/proto/src/main/kotlin/com/blustroke/proto/Layout.kt
- android/app/src/main/java/com/blustroke/app/


== Risks

- Windows and macOS disagree about dead keys and some level-three bindings,
- so the flag buys the level, not per-OS correctness.

