#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Qwen3-ASR-1.7B as an offline catalog entry",
  priority: 5,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 30),
  links: depends-on(
    "add-the-qwen3-asr-offline-family-and-its-tokenizer-directory.typ",
    "drop-the-second-pass-and-let-any-model-dictate.typ",
  ),
)

== AS-IS

Once the qwen3-asr family lands, only the 0.6B export has a pinned entry. The
1.7B int8 export exists at ModelScope (`model_1.7B`, about 2.4 GB: 48 MB
frontend, 314 MB encoder, 2.04 GB decoder), and sherpa-onnx has an open
request to ship it (k2-fsa/sherpa-onnx#3535).


== TO-BE

`qwen3-asr-1.7b` is a pinned catalog entry that a phone with the memory can
install. The picker shows its measured latency and RAM before the download,
and dictation or batch transcription uses it like any other offline model.


== Plan

+ Pin the frontend, encoder, decoder and tokenizer with sha256 from
  ModelScope, and sanity-check the sizes.
+ Measure init, RTF, peak RSS and the repetition-collapse behavior on the
  Honor, and record them in the entry.
+ Show download size and expected RAM in the picker before the download.


== Acceptance

+ The entry installs, verifies and transcribes the sample, and the
  measurements are recorded.
+ A device without the memory sees the cost before downloading.
+ `just android check` and `just fix-check` are green.


== Non-goals

- none

== Files

- android/app/src/main/assets/model-catalog.txt
- .just/android.just


== Risks

- The 1.7B decoder is known to loop on sung input (sherpa's guard cites
  k2-fsa/sherpa-onnx#3535); expect the runtime, not the model card.
- A 2.4 GB download on a metered connection needs a size warning.

