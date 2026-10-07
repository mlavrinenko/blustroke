#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Qwen3-ASR-1.7B as an offline catalog entry",
  priority: 3,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    7,
  )[Pinned the ModelScope 1.7B int8 export, measured it on the Honor and recorded RTF 1.12 / 3028 MB / init 9.4 s in the entry.],
  links: depends-on(
    "add-the-qwen3-asr-offline-family-and-its-tokenizer-directory.typ",
  ),
  due: on(2026, 12, 31),
)

== AS-IS

Once the qwen3-asr family lands, only the 0.6B export has a pinned entry. The
1.7B int8 export exists at ModelScope (`model_1.7B`, about 2.4 GB: 48 MB
frontend, 314 MB encoder, 2.04 GB decoder), and sherpa-onnx has an open
request to ship it (k2-fsa/sherpa-onnx#3535, opened 2026-04-20); v1.13.8
(2026-09-10) did not ship it.


== TO-BE

`qwen3-asr-1.7b` is a pinned catalog entry that a phone with the memory can
install. The picker shows its measured latency and RAM before the download,
and dictation or batch transcription uses it like any other offline model.
The pin waits for sherpa's own bundle rather than reaching for ModelScope;
after 2026-12-31, if #3535 has not landed, decide between pinning the
ModelScope export and waiting another quarter.


== Plan

+ Pin the frontend, encoder, decoder and tokenizer with sha256 from
  ModelScope, and sanity-check the sizes.
+ On 2026-12-31 open https://github.com/k2-fsa/sherpa-onnx/issues/3535 and
  https://github.com/k2-fsa/sherpa-onnx/releases/tag/asr-models: if the issue
  is closed and the release lists a `sherpa-onnx-qwen3-asr-1.7B-int8-*.tar.bz2`
  asset, pin that bundle; if not, decide between the ModelScope export and
  waiting another quarter.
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

