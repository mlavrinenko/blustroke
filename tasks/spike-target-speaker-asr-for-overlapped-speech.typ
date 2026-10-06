#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Spike target-speaker ASR for overlapped speech",
  priority: 9,
  tags: ("android", "stt", "diarization", "spike"),
  status: accepted(2026, 9, 30),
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

- TODO: the decision, with the measurement behind it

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

