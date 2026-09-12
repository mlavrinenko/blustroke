#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Measure offline STT on the Honor",
  priority: 7,
  tags: ("android", "stt", "spike"),
  status: done(2026, 9, 12)[sherpa-onnx chosen as the default engine],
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

- Default engine is **sherpa-onnx** with the streaming zipformer English
  2023-06-26 int8 model. On the Honor it beats Moonshine by ~5x in real time
  (RTF 0.086-0.092 vs 0.437-0.451), ~6x in partial latency (28.5-30.0 ms vs
  187-194 ms) and ~120 MB in peak RSS (315-319 MB vs 436-443 MB), at the cost
  of a ~3 s init versus 0.17 s.
- Moonshine Voice stays behind the `SttEngine` seam as the second engine and
  ships as its own APK (duplicate `libonnxruntime.so`), not in v1.
- The ~3 s sherpa init means the foreground service must load the model off
  the main thread behind a "starting" state.
- Live mic partial latency was not measured (silent room); the WAV path is the
  deterministic measurement and the mic path paced at RTF ~1, so the feed keeps
  up. The second phone is ruled out for now.
- Recorded in ROADMAP.md phase 4.


== Non-goals

- The full app; this probe has a record button and a log view only.


== Files

- ROADMAP.md
- android/ (probe project)


== Risks

- The Honor is GMS-free; the probe must not depend on Play services.
- The Android SDK is not in the dev shell yet; the probe may need a local
  Android Studio or a nixpkgs androidenv addition.

