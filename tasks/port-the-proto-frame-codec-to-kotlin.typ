#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Port the proto frame codec to Kotlin",
  priority: 7,
  tags: ("android", "proto"),
  status: wip(2026, 9, 12)[port delegated to a background worker],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 5],
)

== AS-IS

- The BLE wire format lives in the Rust `proto` crate: a u16 length, opcodes
  0x01 Text / 0x02 ReleaseAll / 0x03 Ping / 0x04 Reset, the US-layout
  character-to-stroke mapping and the snapshot diff, all pinned by golden
  vectors.
- The Android app is Kotlin and has no codec, so the phone cannot produce a
  frame to send.


== TO-BE

- A Kotlin codec mirrors `proto`: frame encode/decode, the US layout mapping
  and the snapshot diff, byte-for-byte identical to the Rust vectors.
- JVM unit tests run in the Gradle build and fail on any drift from the shared
  vectors.


== Plan

+ Mirror `proto/src/{frame,layout,diff}.rs` in Kotlin, independent of Android
  APIs so the tests are plain JVM.
+ Extract the golden vectors into one textual file both suites read, so Rust
  and Kotlin cannot drift silently.
+ Wire the Kotlin tests into the Gradle test task and add a `just android-test`
  recipe.


== Acceptance

+ Kotlin tests pass against the shared vectors via `just android-test`.
+ For the same snapshots, Kotlin produces the same bytes as Rust.
+ The codec's tests need no Android SDK.


== Non-goals

- BLE transport, microphone capture or STT.
- The dongle firmware.


== Files

- android/
- proto/
- Justfile


== Risks

- A shared vector format needs a small parser on each side and a stable shape.
- Gradle test wiring adds build time to the probe builds.

