#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Spike target-speaker ASR for overlapped speech",
  priority: 9,
  tags: ("android", "stt", "diarization", "spike"),
  status: wip(2026, 10, 7),
  links: related(
    "diarize-transcripts-from-any-engine.typ",
  )[informs the overlap label],
)

== AS-IS

The diarization phase labels a region where two speaker runs overlap
overlap/uncertain instead of separating the voices. Nothing in the pinned
stack separates simultaneous speech: sherpa-onnx has no target-speaker ASR
path (k2-fsa/sherpa-onnx#2621) and does not support Sortformer
(k2-fsa/sherpa-onnx#3497); its separation models are music stems only.
Research found three candidate routes: NVIDIA multitalker-parakeet-streaming
0.6B with Sortformer v2.1 (NVIDIA Open Model License, int8 ONNX exists,
likely +1.5-2.5 GB), a 6 MB streaming TSE Conv-TasNet conditioned on a
192-d ECAPA embedding (undeclared license, hobby weights), and
MossFormer2_SS_16K (Apache-2.0, best quality, offline, ~331 GMAC/s, needs an
ONNX export).


== TO-BE

A measured go/no-go: for each candidate that fits the phone, numbers for
RAM, RTF and overlap attribution quality on the Honor, against the existing
pyannote plus Whisper path; then either a task to integrate the winner or a
recorded decision to keep overlap/uncertain.


== Time-box

- Two sessions, checkpointed. Session one fits the 6 MB streaming TSE and
  records its RAM, RTF and attribution numbers; a no-go there stops the spike
  and writes the outcome.
- Session two, only on the maintainer's go, measures the NVIDIA pair
  (multitalker parakeet int8 + Sortformer v2.1).
- MossFormer2 is out unless both come in cheap and the budget is left.

== Plan

+ Fit the cheapest candidate first: the 6 MB streaming TSE behind a raw ORT
  session, and measure RAM, RTF and whether the existing embeddings drive
  it.
+ Measure NVIDIA multitalker parakeet int8 plus Sortformer v2.1 on the Honor
  for RAM and RTF; it is the only candidate designed for full overlap.
+ If both miss the budget, export MossFormer2_SS_16K to ONNX and measure its
  offline pass over an overlap fixture.
+ Write the numbers and a go/no-go into the task before retiring it.


== Acceptance

+ Each candidate that fits has RAM, RTF and attribution quality recorded.
+ A go/no-go names the winner or records that overlap/uncertain stands, and
  names which tasks change as a result.
+ No production code is merged from this spike.


== Outcome

- Session one is a no-go, decided off-device. The 6 MB streaming TSE
  (`penta2himajin/tse-conv-tasnet-48k`) is gone from the Hub: an anonymous
  fetch answers 401, the author's model list no longer carries it, hf-mirror
  answers 401 too, and the `mellonella` tree ships no ONNX. More decisive
  than the missing file: the author's own cross-corpus addendum (2026-05-19,
  `docs/decisions.md` in https://github.com/penta2himajin/mellonella) reports
  the published epoch-45 checkpoint losing 44–54 dB SI-SDR on LibriTTS-R
  with near-zero cross-correlation to the clean target — it does not perform
  target-speaker extraction on that out-of-distribution corpus. No RAM, RTF
  or attribution number is worth taking on a model that does not extract, so
  no phone run happened and session one closed on the time-box checkpoint.
- Session two (NVIDIA multitalker parakeet int8 + Sortformer v2.1) waits on
  the maintainer's go, as the time-box requires. The cost to open it is lower
  than the plan assumed: the ONNX pair already exists (`encoder.int8.onnx`
  657 MB and `decoder_joint.int8.onnx` 9 MB, smcleod's export) and Sortformer
  v2.1 has an ONNX too (492 MB, in `altunenes/parakeet-rs`), and parakeet-rs
  runs the loop (`MultitalkerASR`), so no export and no custom pipeline. What
  stays uncertain is the phone: NVIDIA runs one encoder pass per active
  speaker per chunk, so two speakers are two 600M passes per chunk on the
  Honor's Kirin 810 with 4.1 GB free; RTF is the number to take.
- With no candidate measured, overlap/uncertain stands and no task changes:
  `diarize-transcripts-from-any-engine.typ` keeps its overlap label. If
  session two does not run, this outcome is the spike's decision.

== Non-goals

- Shipping any of these models.
- Non-commercial weights (USEF-TSE, Sortformer v1, Bandit 4-stem).


== Files

- docs/android-diarization.md


== Risks

- The cheap TSE model is an unlicensed hobby release and its embedding space
  may not match ours.
- The RAM on mid-range phones may rule out every candidate.


== References

- NVIDIA multitalker streaming parakeet:
  https://huggingface.co/nvidia/multitalker-parakeet-streaming-0.6b-v1 and its
  int8 ONNX: https://huggingface.co/smcleod/multitalker-parakeet-streaming-0.6b-v1-onnx-int8
- Sortformer v2.1: https://huggingface.co/nvidia/diar_streaming_sortformer_4spk-v2.1
- ONNX runner precedent: https://github.com/altunenes/parakeet-rs
- Streaming TSE Conv-TasNet: https://huggingface.co/penta2himajin/tse-conv-tasnet-48k
- MossFormer2 separation: https://huggingface.co/alibabasglab/MossFormer2_SS_16K
- sherpa-onnx has no target-speaker path (k2-fsa/sherpa-onnx#2621) and no
  Sortformer support (k2-fsa/sherpa-onnx#3497).

