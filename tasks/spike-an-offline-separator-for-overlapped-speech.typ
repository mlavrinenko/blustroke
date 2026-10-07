#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Spike an offline separator for overlapped speech",
  priority: 7,
  tags: ("android", "stt", "diarization", "spike"),
  status: proposed(2026, 10, 7),
)

== AS-IS

A word inside an overlapped region takes the color of the run that covers
it most (`speakerAt` in `Diarization.kt`), so two people talking at once are
attributed to one of them. The 2026-10 spike ruled out the two
target-speaker routes it had — the 6 MB streaming TSE was withdrawn and
NVIDIA's 0.6B multitalker ASR runs at RTF 0.97 on a desktop — and
sherpa-onnx has no separation path (k2-fsa/sherpa-onnx#2621).


== TO-BE

A measured go/no-go for one phone-sized separator used offline on the
finalized window: SI-SNRi on the synthetic overlap fixture on the host,
then RTF and peak RSS on the Honor after int8 quantization; then either a
task to integrate the winner or a recorded decision to keep
overlap/uncertain.


== Plan

+ Run the SepFormer-WHAMR 16 kHz ONNX (`tonythethompson/SepFormer-WhamR16k-ONNX`,
  Apache-2.0, 101 MB fp32 plus a 6 MB OSD model) on the overlap fixture and
  score SI-SNRi against the known clean components; measure host RTF.
+ If quality holds, quantize to int8 and measure RTF and peak RSS on the
  Honor.
+ If WHAMR misses, try OpenSpeakerBeam-SS (MIT, 7.6M params, needs an ONNX
  export and a Resemblyzer cue) and prune MossFormer2-SS 16K int8
  (Apache-2.0, 91 MB) with one host RTF run.
+ Write the numbers and a go/no-go into the task before retiring it.


== Acceptance

+ The chosen separator has SI-SNRi on the synthetic overlap and RTF and
  peak RSS on the Honor, or a named reason it was not measured.
+ A go/no-go names the winner or records that overlap/uncertain stands, and
  names which tasks change.
+ No production code is merged from this spike.


== Non-goals

- Live separation; offline on a finalized segment or window is enough.
- Non-commercial weights (USEF-TSE and the like).
- Shipping any model.


== Files

- docs/android-diarization.md


== Risks

- SepFormer is a 26M-parameter transformer; the Honor's CPU may put it
  outside the offline latency budget even after int8.
- WHAMR is English and WHAM-noise; synthetic TTS overlap may separate
  differently from real speech.
- Blind separation yields two streams, so mapping them back to the session
  book needs embeddings on each stream.

