#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Measure offline STT on the Honor",
  priority: 7,
  tags: ("android", "stt", "spike"),
  status: proposed(2026, 9, 11),
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 4]
    + depends-on("stand-up-the-android-build-toolchain.typ")
    + depends-on("probe-sherpa-onnx-streaming-on-the-honor.typ")
    + depends-on("probe-moonshine-streaming-on-the-honor.typ"),
)

== AS-IS

sherpa-onnx's real-time factor on the Honor BMH-AN10 is unproven, and the
default model (streaming zipformer 2023-06-26 int8, ~73 MB) was chosen from
published sizes, not measurements. Moonshine has not run on the device.


== TO-BE

A decision, backed by numbers: which engine and model ship as the default,
whether the Honor keeps up with live partials, and how much memory and
battery the foreground service costs.


== Time-box

- one evening with the phone and a probe APK


== Plan

+ Build a minimal probe APK around the sherpa-onnx streaming zipformer and
  the Moonshine tiny model.
+ Measure real-time factor, peak RSS, partial-update latency and battery
  draw over a 10-minute dictation on the Honor.
+ Repeat the same clip on the second phone for contrast if it is at hand.
+ Write the numbers into ROADMAP.md and name the default model.


== Acceptance

+ A measurement table exists for both engines on the Honor, with RTF < 1
  and enough margin for live partials.
+ The default engine and model are recorded in ROADMAP.md.
+ The second phone is either measured or explicitly ruled out.


== Outcome

- The decision, with the measurement behind it


== Non-goals

- The full app; this probe has a record button and a log view only.


== Files

- ROADMAP.md
- android/ (probe project)


== Risks

- The Honor is GMS-free; the probe must not depend on Play services.
- The Android SDK is not in the dev shell yet; the probe may need a local
  Android Studio or a nixpkgs androidenv addition.

