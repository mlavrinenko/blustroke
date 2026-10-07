#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Spike an offline separator for overlapped speech",
  priority: 7,
  tags: ("android", "stt", "diarization", "spike"),
  status: done(
    2026,
    10,
    7,
  )[SepFormer-WHAMR 16 kHz int8 (Apache-2.0, 30 MB): the synthetic overlap separates at +10.4 dB avg SI-SNRi with ~29 dB crosstalk and no int8 loss; the Honor measures RTF 3.2 at 2 threads and 2.1 at 4, with 210 MB peak RSS for a 2 s patch and 516 MB for 7.7 s. Go as an opt-in offline pass on short patches; live colouring is out. Harness in var/spike-separator/; integration is fvc.],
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


== Outcome

- Go, as an opt-in offline pass. `tonythethompson/SepFormer-WhamR16k-ONNX`
  (Apache-2.0): the fixture's two clean sources are known, so the score is
  exact — each stream sits ~29 dB down on the other source, and the best
  permutation gives SI-SNRi +2.1 dB for the man and +19.0 dB for the woman
  (avg +10.4 dB). Dynamic int8 (`quantize_dynamic`, QUInt8) costs 0.1 dB and
  shrinks 106 MB → 30 MB.
- On the Honor (BMH-AN10, Kirin 810) with the int8 model: RTF 3.2 at 2
  threads, 2.1 at 4, 2.2 at 8 — the two big cores cap it. Peak RSS scales
  with the patch: 210 MB for 2 s, 459 MB for 4 s, 516 MB for 7.7 s, and the
  host reads 1.46 GB for a 20 s window, so the unit is a short patch, not
  the diarization window.
- A 2 s overlap patch costs ~4 s at 4 threads; the colors arrive after the
  segment ends. Live colouring cannot use it.
- The runner is a C program against the ORT C API the app already ships
  (`libonnxruntime.so` 1.28.2 from the APK) built with NDK r27d; harness in
  `var/spike-separator/` (gitignored). OpenSpeakerBeam-SS and MossFormer2-SS
  were not run: WHAMR passed and MossFormer2 is heavier by design. The OSD
  ONNX beside the separator is not needed; the app already knows when two
  runs overlap.
- Integration filed as `color-overlapped-words-from-separated-streams.typ`
  (fvc).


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

