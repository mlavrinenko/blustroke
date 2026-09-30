#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add the Qwen3-ASR offline family and its tokenizer directory",
  priority: 5,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 30),
)

== AS-IS

`ModelFamily` has transducer, tone-ctc, whisper, moonshine and sense-voice;
`offlineModelConfig` builds only those three offline configs. The pinned
sherpa-onnx v1.13.8 already supports offline Qwen3-ASR: its JNI reads a
`qwen3Asr` config and the vendored Kotlin API carries
`OfflineQwen3AsrModelConfig`. `ModelFiles` resolves every role to one file,
while Qwen3's tokenizer is a directory (`vocab.json`, `merges.txt`,
`tokenizer_config.json`).


== TO-BE

A `qwen3-asr` family builds `OfflineQwen3AsrModelConfig` from
conv-frontend, encoder, decoder and tokenizer roles; the catalog, downloader
and pusher can install a directory role; and a pinned 0.6B int8 entry is
usable through the current second-pass path. The 1.7B entry is a later task.


== Plan

+ Teach `ModelFiles` and `ModelStore` a directory role (or roles landing in a
  named subdirectory), with JVM tests.
+ Add the family to `ModelCatalog` and a branch to `offlineModelConfig` with
  the four paths and `numThreads`.
+ Pin the 0.6B int8 files from ModelScope `zengshuishui/Qwen3-ASR-onnx` in
  `model-catalog.txt` with sha256, and fetch via `just android model`.
+ Measure init, RTF and peak RSS on the Honor and record them in the entry.


== Acceptance

+ `just android model qwen3-asr-0.6b` fetches and verifies the files.
+ The entry can be picked as the second pass and revises the English sample.
+ `just android check` and `just fix-check` are green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/ModelFiles.kt
- android/app/src/main/java/com/blustroke/app/ModelStore.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/assets/model-catalog.txt
- .just/android.just


== Risks

- The ModelScope URLs can move; the pinned sha256 is the defense.

