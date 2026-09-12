#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a selectable second engine",
  priority: 4,
  tags: ("android", "stt"),
  status: cancelled(
    2026,
    9,
    12,
  )[Moonshine measured ~5x slower; revisit if a phone or model makes it competitive],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + related("download-and-select-better-stt-models.typ")[model catalog],
)

== AS-IS

- `SttEngine` exists only as an informal seam: one engine, sherpa-onnx, is
  compiled in. Moonshine Voice was measured (faster init, ~5x slower real time,
  more memory) and lives in a separate probe APK. Both bundle
  `libonnxruntime.so`, so linking both into one APK collides on the native
  library.

== TO-BE

- Either two engines are selectable in the product, or the product ships one
  engine and the choice becomes a build flavor, with the decision documented.
  `SttEngine` is a real interface with engine selection and a per-engine model
  catalog.

== Plan

+ Decide: share one ONNX Runtime between engines, or ship one engine per build
  flavor or APK. No `pickFirsts`.
+ Promote `SttEngine` from the probes to a real interface with a factory keyed
  by engine id.
+ Add Moonshine as the second engine where its fast init or a low-memory mode
  justifies it, reusing the pinned probe catalog.
+ Document the packaging and the tradeoff in ROADMAP.md.

== Acceptance

+ The engine choice is recorded and a build contains no duplicate native
+ library.
+ Selecting Moonshine runs streaming on the Honor and types through the same
+ BLE path.
+ `just check` and `just android-test` are green.

== Non-goals

- More than two engines.
- Non-English models.

== Files

- android/
- Justfile
- ROADMAP.md

== Risks

- Sharing an ONNX Runtime means matching versions and load paths; flavors mean
  two APKs to keep in step.
- Moonshine's higher memory and latency may keep it a poor default on this
  phone.
