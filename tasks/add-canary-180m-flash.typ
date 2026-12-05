#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Canary 180M flash",
  priority: 6,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF and RSS still pending],
  links: depends-on("add-parakeet-tdt-0-6b-v3.typ")[the de/fr/es tags],
)

== AS-IS

No `canary` family exists. Canary 180M flash (NVIDIA, CC-BY-4.0) is a 182M
parameter offline model for English, German, French and Spanish, 198 MB, with
Common Voice 16.1 WER en 6.99, de 4.03, es 3.31, fr 5.88. It takes a source and
a target language, and the app has no way to pass either.

== TO-BE

`canary-180m-flash` is a catalog entry that transcribes the four languages it
covers, with both language fields resolved from the entry's coverage and the
active device's hint, the way Whisper's language already is.

== Plan

+ Add `ModelFamily.CANARY("canary")` with the `offlineModelConfig` arm building
  `OfflineCanaryModelConfig(encoder, decoder, srcLang, tgtLang, usePnc = true)`.
  `ModelFamily` is matched exhaustively in four places, so the same change
  touches `streaming` and `canBeam` in `ModelCatalog.kt`, `offlineModelConfig`
  in `OfflineSession.kt`, and the offline error arm of
  `SherpaSession.modelConfig`.
+ Resolve the language like `whisperLanguage`: a focused entry pins its one
  language, a multilingual one takes the device hint when the entry covers it,
  and falls back to `en` otherwise. Unlike Whisper, Canary has no auto-detect,
  so the empty string is not a valid value and `en` is the floor.
+ Add the catalog entry: `name Canary 180M flash int8`, `encoder.int8.onnx`,
  `decoder.int8.onnx`, `tokens.txt` and the shared `silero_vad.onnx`, from
  `huggingface.co/csukuangfj/sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8`;
  `mode offline`, `family canary`, `languages en de fr es`, `size 198`. Add
  `canary` to the header's `family` list.
+ Pin each file's sha256 from the repo's LFS oid, or write `unpinned` for a
  first `just android model` run and record the hash it prints.
+ Fetch and install: `just android model canary-180m-flash`, `just android
  install`, `just android push-models`.
+ Measure with the WAV probe: activate the entry in the picker, then
  `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample-de.wav`
  for each of `sample.wav`, `sample-de.wav`, `sample-fr.wav` and
  `sample-es.wav`. The run stores `probe_rtf_<id>` and `probe_rss_<id>` in
  `blustroke.xml`, which the Models row shows as `WAV probe`; copy both into
  the entry. The hint is the active device's first language, so put the
  fixture's layout first on the device before each run (Devices, then the
  device's layout cycle); an English device decodes every fixture as `en`.
+ Update `docs/android-models.md` with the measurements.

== Acceptance

+ The entry installs, verifies its hashes and transcribes all four fixtures.
+ Probe RTF and peak RSS are recorded, and the language resolution has a JVM
   test for the focused, hinted and uncovered cases.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- Translation (`srcLang` different from `tgtLang`); this is dictation.
- The 1B Canary, which is a different size class.
- Russian, which Canary does not cover.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/test/java/com/blustroke/app/
- docs/android-models.md

== Risks

- A wrong language pair mis-decodes rather than failing, so the resolution
  needs the same test coverage Whisper's has.
- 198 MB is a cheap download, but the model is 182M parameters and its peak
  RSS is unmeasured on this phone.
- It covers four of the five layouts; a Russian device gets nothing from it.
