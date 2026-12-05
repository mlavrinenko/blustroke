#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Rumble-2-Flash",
  priority: 5,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF and RSS still pending],
  links: depends-on("add-parakeet-tdt-0-6b-v3.typ")[the de/fr/es tags],
)

== AS-IS

The `qwen3-asr` family already runs Qwen3-ASR 0.6B and 1.7B. Rumble-2-Flash
(Reson8, Apache-2.0) is a 0.5B Qwen3-ASR derivative with the same
`conv_frontend` / `encoder` / `decoder` / `tokenizer` layout, 45 languages and
Open ASR Leaderboard English 6.60, de 5.52, es 3.73, fr 7.21, for 628 MB. It
is the cheapest candidate in the landscape: a catalog entry and nothing else.

== TO-BE

`rumble-2-flash` is a catalog entry that downloads, verifies and dictates like
the Qwen3-ASR entries, with no Kotlin change.

== Plan

+ Add the catalog entry with the eleven files: `name Rumble-2-Flash int8`,
  `conv_frontend.onnx`, `encoder.int8.onnx`, `decoder.int8.onnx` and the eight
  `tokenizer/` files (`added_tokens.json`, `config.json`,
  `generation_config.json`, `merges.txt`, `special_tokens_map.json`,
  `tokenizer.json`, `tokenizer_config.json`, `vocab.json`), from
  `huggingface.co/csukuangfj/sherpa-onnx-rumble-2-flash-int8-2026-12-04`;
  `mode offline`, `family qwen3-asr`, `languages en ru de fr es`, `size 628`.
  The tokenizer is eight `file tokenizer tokenizer/<name>` lines; `ModelFiles`
  resolves the role to their shared parent directory.
+ Pin each file's sha256 from the repo's LFS oid, or write `unpinned` for a
  first `just android model` run and record the hash it prints.
+ Fetch and install: `just android model rumble-2-flash`, `just android
  install`, `just android push-models`.
+ Measure with the WAV probe: activate the entry in the picker, then
  `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample-ru.wav`
  for each of the five fixtures. The run stores `probe_rtf_<id>` and
  `probe_rss_<id>` in `blustroke.xml`, which the Models row shows as `WAV
  probe`; copy both into the entry.
+ Compare it against `qwen3-asr-0.6b` on the English and Russian fixtures and
  write the difference into `docs/android-models.md`.

== Acceptance

+ The entry installs, verifies its hashes and transcribes all five fixtures.
+ Probe RTF and peak RSS are recorded, and the comparison against Qwen3-ASR
  0.6B is written down.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- The other 40 languages; the app has no tags for them.
- Replacing the Qwen3-ASR entries.

== Files

- android/app/src/main/assets/model-catalog.txt
- docs/android-models.md

== Risks

- 628 MB download; the tokenizer is eight files, so one missing pin fails the
  load rather than the download.
- It is a Qwen3-ASR derivative, so the family's `maxNewTokens` default of 128
  applies and a long window can truncate; the probe must use a full-length
  fixture.
- The published WER is on an H200 with vLLM, not on a phone CPU.
