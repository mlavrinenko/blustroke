#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Omnilingual 300M CTC",
  priority: 6,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF and RSS still pending],
  links: depends-on("add-parakeet-tdt-0-6b-v3.typ")[the de/fr/es tags],
)

== AS-IS

No `omnilingual` family exists. Omnilingual ASR 300M CTC v2 (Meta, Apache-2.0)
covers 1600+ languages in one 348 MB model file, with no language hint: it is
a CTC model that reads whatever it is given. It is the only candidate that
covers every layout the dongle carries without being told which one it is.

== TO-BE

`omnilingual-300m-ctc` is a catalog entry that transcribes any of the five
layouts, and the doc states where it loses to a dedicated model so it is
offered as a coverage entry rather than a default.

== Plan

+ Add `ModelFamily.OMNILINGUAL("omnilingual")` with the `offlineModelConfig`
  arm building `OfflineOmnilingualAsrCtcModelConfig(model)`. `ModelFamily` is
  matched exhaustively in four places, so the same change touches `streaming`
  and `canBeam` in `ModelCatalog.kt`, `offlineModelConfig` in
  `OfflineSession.kt`, and the offline error arm of `SherpaSession.modelConfig`.
+ Add the catalog entry: `name Omnilingual 300M CTC int8`, `model.int8.onnx`,
  `tokens.txt` and the shared `silero_vad.onnx`, from
  `huggingface.co/csukuangfj/sherpa-onnx-omnilingual-asr-1600-languages-300M-ctc-int8-2025-11-12`;
  `mode offline`, `family omnilingual`, `languages en ru de fr es`, `size 348`.
  Add `omnilingual` to the header's `family` list.
+ Pin each file's sha256 from the repo's LFS oid, or write `unpinned` for a
  first `just android model` run and record the hash it prints.
+ Add the JVM tests: the catalog parses the entry, and `offlineModelConfig`
  wires the model and the tokens.
+ Fetch and install: `just android model omnilingual-300m-ctc`, `just android
  install`, `just android push-models`.
+ Measure with the WAV probe: activate the entry in the picker, then
  `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample-ru.wav`
  for each of the five fixtures. The run stores `probe_rtf_<id>` and
  `probe_rss_<id>` in `blustroke.xml`, which the Models row shows as `WAV
  probe`; copy both into the entry.
+ Compare each language against the dedicated entry for it and write the gap
   into `docs/android-models.md`.

== Acceptance

+ The entry installs, verifies its hashes and transcribes all five fixtures.
+ Probe RTF and peak RSS are recorded, and the per-language comparison against
   the dedicated entries is written down.
+ The catalog comment says the entry lists the tags the app knows, not the
   model's coverage.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- The 1600-language list; the registry names five.
- The 1B variant, which is 750 MB.
- Fine-tuning or language adaptation.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/test/java/com/blustroke/app/
- docs/android-models.md

== Risks

- A 300M CTC is likely weaker than a dedicated model on high-resource
  languages; the comparison decides whether it is worth offering at all.
- The token set is 86 KB and the output may need normalization the app does not
  do, so the probe transcript is the check.
- 348 MB and an unmeasured peak RSS on this phone.
