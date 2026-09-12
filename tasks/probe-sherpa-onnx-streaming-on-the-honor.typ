#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Probe sherpa-onnx streaming on the Honor",
  priority: 7,
  tags: ("android", "stt"),
  status: done(2026, 9, 12),
)

== AS-IS

- The Android app is a static screen: no engine, no audio capture, no model.
- sherpa-onnx has no Maven artifact; its Android .so files and Kotlin API come
  from the pinned v1.13.8 release tarball, and the streaming zipformer int8
  model (~73 MB) lives on HuggingFace.
- Nothing about the Honor's throughput is measured yet.


== TO-BE

- The app grows a probe screen: Start/Stop, live partial text, and one line per
  run with audio seconds, wall clock, real-time factor and peak RSS.
- A pinned, reproducible `just` recipe fetches the .so files, the Kotlin API
  and the model into gitignored paths; the model is pushed to the device, not
  bundled into the APK.
- Numbers from a run on the Honor are written into ROADMAP.md.


== Plan

+ Fetch the pinned sherpa-onnx Android release, extract the arm64-v8a .so
  files and the Kotlin API sources (or build the AAR) with a recipe pinned by
  URL and sha256; gitignore the payloads.
+ Fetch the streaming zipformer 2023-06-26 int8 encoder/decoder/joiner and
  tokens.txt; push them to the app's external files dir with adb.
+ Feed the online recogniser from mic capture (WAV playback as fallback) and
  show partials plus per-run RTF and peak RSS.
+ Build, install on the Honor, run it and record the numbers.


== Acceptance

+ `just android-build` still builds and the fetch recipe is idempotent.
+ On the Honor the probe transcribes the sample with RTF below 1 and shows
  partials while audio is fed.
+ A measurement line (RTF, peak RSS, partial latency) is recorded in
  ROADMAP.md under phase 4.
+ No large binary is committed to git.


== Non-goals

- Moonshine (its own probe task) and the engine decision.
- The real dictation UI, foreground service or BLE.
- Bundling the model inside the APK.


== Files

- android/
- Justfile
- ROADMAP.md
- CHANGELOG.md


== Risks

- The release tarball or HuggingFace may be unreachable; record hashes and a
  fallback mirror.
- Mic capture on a GMS-free Honor may misbehave; WAV playback is the fallback.
- The sherpa Kotlin API is versioned and lightly documented; pin v1.13.8.


== Outcome

- On the Honor: the 7.12 s sample recogniser ran at **RTF 0.089-0.093** (~11x
  real time), 29-30 ms partial latency, 319-321 MB peak RSS (`VmHWM`), with
  recogniser init 3.1-3.4 s.
- The mic path paced at audio rate (RTF 1.009) but captured silence while the
  phone was PIN-locked, so real-speech partials are not yet confirmed.
- APK 34.8 MB, mostly native libs; the model and WAV stay on the device. The
  fetch recipes (`android-sherpa`, `android-models`) are pinned and idempotent;
  no large binary is committed. `just check` green. Commits `fdbfa06`,
  `4c94d53`, `0d2c665`.

