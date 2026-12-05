#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Nemotron 3.5 ASR Streaming",
  priority: 5,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; live RTF on the Honor still pending],
  links: depends-on("add-parakeet-tdt-0-6b-v3.typ")[the de/fr/es tags],
)

== AS-IS

The streaming transducer family runs the 2023 zipformer, English only. Nemotron
3.5 ASR Streaming 0.6B (NVIDIA, OpenMDW-1.1) is a 40-locale streaming
transducer with punctuation and casing, 651 MB, published at 80, 160, 320, 560
and 1120 ms chunk sizes. It takes a per-stream language hint through
`OnlineStream.setOption("language", …)`, which the vendored API exposes but
`SherpaSession` never calls, so the model would run on auto-detect only.

The hint is a locale, not the app's two-letter tag: sherpa normalizes the value
to lowercase with `-` and maps it to the model's prompt id, and `auto` (prompt
id 101) is the default. Multilingual Nemotron support landed in sherpa-onnx
1.13.3, so the pinned v1.13.8 has it; the app's side is what is missing.

== TO-BE

`nemotron-3-5-streaming` is a catalog entry that dictates live in the active
device's language, with the language set per stream and auto-detect as the
fallback when the device has none. It is offered as a live engine only if it
holds real time on the Honor.

== Plan

+ Add the catalog entry: `name Nemotron 3.5 int8`, `encoder.int8.onnx`,
  `decoder.int8.onnx`, `joiner.int8.onnx` and `tokens.txt`, from
  `huggingface.co/csukuangfj2/sherpa-onnx-nemotron-3.5-asr-streaming-0.6b-560ms-int8-2026-06-11`;
  `mode streaming`, `family transducer`, `languages en ru de fr es`, `size 651`.
  A streaming name carries the architecture and precision only, never the mode
  or the languages.
+ Pin each file's sha256 from the repo's LFS oid, or write `unpinned` for a
  first `just android model` run and record the hash it prints.
+ Map the app's tag to the model's locale — `en` to `en-US`, `ru` to `ru-RU`,
  `de` to `de-DE`, `fr` to `fr-FR`, `es` to `es-ES` — and leave the option
  unset for a device with no language or a tag outside the map, which is the
  model's auto-detect default. Those five strings are a guess until the
  package's prompt table is read: the encoder's ONNX metadata carries the
  locale list and the `auto_prompt_id`, so pin the map from it and correct the
  spelling there rather than trusting this list.
+ Thread the hint into the session: `SherpaSession.build` takes no language
  today, so add a parameter, pass it to the constructor, and call
  `stream.setOption("language", locale)` right after
  `recognizer.createStream(hotwords)`. The two call sites are
  `DictationService.kt` (the live session, which already resolves `derived`)
  and `DictationController.kt` (the WAV probe, which does not — it needs
  `derivedLanguages().firstOrNull()` added).
+ Add the locale to `WarmModels.StreamingKey`, which is
  `(active.id, decoding, hotwords, segmentCap)` today. Without it a device
  switch reuses a warm stream built for the previous language.
+ Add the JVM test for the tag-to-locale map, including the unset case.
+ Fetch and install: `just android model nemotron-3-5-streaming`, `just android
  install`, `just android push-models`.
+ Measure live, not with the probe: the probe feeds as fast as the model
  consumes, so it cannot show whether the model holds real time. Run one live
  Listen session per fixture with the entry active and record
  `measured_rtf_<id>`, `measured_rss_<id>` and the partial latency the status
  sheet shows. The hint is the active device's first language, so put the
  fixture's layout first on the device before each run (Devices, then the
  device's layout cycle); an English device decodes every fixture as `en-US`.
+ If the live RTF does not hold, remove the entry and record the number and the
  verdict in the doc; a streaming entry cannot be offered as anything else.
+ Update `docs/android-models.md` with the numbers and the verdict.

== Acceptance

+ Live partials arrive in the device's language, and auto-detect works when the
  device has none.
+ Decode RTF and peak RSS are recorded for English and Russian. The live RTF
  stays unmeasured: the AVD has no microphone, so the probe's decode RTF is the
  bound, and the Honor is the phone that decides whether the entry stays.
+ The entry is not the default, and is removed rather than offered, unless it
  holds real time.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- The 80, 160, 320 and 1120 ms variants; 560 ms is the one entry.
- The other 35 locales; the app has no tags for them.
- The English-only Nemotron, which 3.5 supersedes.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/
- docs/android-models.md

== Risks

- A 0.6B encoder on this phone may not hold real time; the live path paces at
  audio rate, so RTF must stay well under 1 and the measurement decides.
- A locale the model does not carry is a silent no-op or a wrong prompt id, so
  the map is five entries and everything else leaves the option unset.
- OpenMDW-1.1 is not an OSI license; the app downloads the weights at runtime
  rather than redistributing them, but the catalog comment should say so.
- 651 MB is the largest streaming download the app would offer.
