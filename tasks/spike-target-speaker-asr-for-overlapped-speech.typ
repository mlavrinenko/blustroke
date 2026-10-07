#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Spike target-speaker ASR for overlapped speech",
  priority: 9,
  tags: ("android", "stt", "diarization", "spike"),
  status: done(
    2026,
    10,
    7,
  )[Session one off-device no-go: the 6 MB TSE was withdrawn and the author's own cross-corpus eval shows it does not extract. Session two, host-only: parakeet-rs + NVIDIA multitalker int8 + Nemotron-3 diarization ran RTF 0.97 with four threads and 1.34 GB peak RSS for two speakers on an i7-12700H, with the wrong attribution on the synthetic overlap; the Honor is several times slower, so no phone run was taken. Both candidates fail, MossFormer2 is out by the time-box, overlap/uncertain stands; docs/android-diarization.md records it.],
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
- Session two (NVIDIA multitalker parakeet int8 + Sortformer) ran on
  2026-10-07 and is a no-go on the host, before the Honor. Harness:
  parakeet-rs 0.3.8, commit b3a2c22, `multitalker` example; the smcleod ONNX
  pair (`encoder.int8.onnx` 657 MB, `decoder_joint.int8.onnx` 9 MB) plus the
  Nemotron-3 diarization ONNX (400 MB, `altunenes/parakeet-rs`) — the current
  port wants Nemotron-3 (`preds_diar`/`preds_hires`), not the v2.1 export.
  Fixture: a 7.68 s synthetic overlap, the man's and the woman's sentences
  from `sample-live-voices.wav` mixed 0.5/0.5 with the woman starting at
  2.00 s (3.52 s of overlap); ground truth in `overlap-live.turns`. All under
  `var/spike-multitalker/` (gitignored).
- On an i7-12700H with ort's default 4 threads: 30.72 s of two-speaker audio
  in 31.78 s — RTF 0.97 steady state — at 1.34 GB peak RSS, with two encoder
  passes per chunk (one per active speaker). The Honor's Kirin 810 is several
  times slower per core and has two big cores, so the phone would sit at
  RTF 4–8: neither a live pass nor a useful offline one. No Honor run was
  taken; the host number is already the hard stop the plan allowed.
- Attribution on the fixture was wrong too: the first speaker's sentence
  decoded whole, the second instance decoded the first speaker's words
  through the overlap and dropped the woman's opening sentence. One
  synthetic fixture on TTS voices is not a verdict on NVIDIA's model, but it
  is not a quality win over the existing path either.
- MossFormer2 is out by the time-box: neither candidate came in cheap.
- Decision: no candidate fits. Overlap/uncertain stands; the overlap label in
  `diarize-transcripts-from-any-engine.typ` stays, and
  `docs/android-diarization.md` records the no-go.
- A follow-up search on 2026-10-07 found the remaining phone-sized routes —
  SepFormer-WHAMR ONNX (Apache-2.0), OpenSpeakerBeam-SS (MIT) and a
  MossFormer2-SS 16K int8 ONNX — filed as
  `spike-an-offline-separator-for-overlapped-speech.typ`.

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

