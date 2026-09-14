#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Clear the dongle bond from the app",
  priority: 5,
  tags: ("android", "firmware", "proto"),
  status: done(
    2026,
    9,
    15,
  )[0x07 clear-bond + PROTOCOL\_VERSION 3; firmware shares the SW1 clear path; Forget gates on the 0x06 read; Rust and Kotlin golden tests green; just check green. On-device re-pair check still manual.],
)

== AS-IS

The dongle's bond is cleared only by a long SW1 press on the hardware
(`docs/firmware.md:63`). The app's "Forget" (`DictationController.kt:494`) can
only close its link and deep-link to Android's Bluetooth settings, because
Android exposes no public bond-removal API and hidden `removeBond()` is
blocked. Both sides must forget, and today neither can be done from the app.


== TO-BE

"Forget" clears the dongle's stored bond over the wire (a new opcode, or a
reset variant), then takes the user to the system Bluetooth settings to remove
the phone's side. The firmware acts on the frame exactly as on the long press
(clear RAM and flash, stop advertising, confirm), and the UI stays honest when
the dongle cannot confirm.


== Plan

+ Add an opcode (for example `0x07 clear-bond`) to `proto/` with golden
  vectors, the Kotlin mirror, and the firmware handler sharing the long-press
  path. Accept it only from a bonded, encrypted peer and never log bond
  material.
+ Wire `forget()` to send it through the live link before opening the
  settings screen; handle no-link and old-firmware cases by gating on the
  `0x06` version read.
+ JVM and Rust golden tests; on-device check that the dongle rejects the old
  bond and only re-pairs through SW1.


== Acceptance

+ Pressing Forget on a linked dongle clears the dongle's bond; that dongle
  re-pairs only through the SW1 window.
+ The phone's side is removed through the system screen the app opens.
+ An old-firmware dongle gets a clear "update firmware first" message, not a
  lost frame.
+ The shared golden vectors stay green in both codecs.


== Non-goals

- Programmatic phone-side unpair; Android blocks it.
- Multi-bond support.


== Files

- proto/src/frame.rs
- proto/testdata/vectors.txt
- firmware/src/
- android/proto/src/main/kotlin/com/blustroke/proto/
- android/app/src/main/java/com/blustroke/app/DictationController.kt


== Risks

- A new opcode widens protocol 2; old firmware must reject it cleanly, which
  the app-side version gate is for.
- A malformed or replayed clear-bond frame would let a peer drop the bond;
  bonded-and-encrypted plus the phone-side action is the intended fence.

