#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Color overlapped words from separated streams",
  priority: 6,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    10,
    7,
  )[Honor (BMH-AN10), zipformer-en-int8 + CAM++: the catalog carries sepformer-wsj02mix-int8 (30 MB, Apache-2.0) behind Settings -> Diarization -> Separate overlapped speech, off by default. The pass cuts a 2 s patch around each overlap, separates it through a JNI shim over the app's own libonnxruntime.so (just android separator-native), matches each stream to the patch's two session speakers (never minting a third), and replaces the patch's runs with 50 ms frames given to the stream leading by 6 dB; a patch whose streams fail to match two speakers keeps the max-overlap runs. The spike's WHAMR int8 is not hosted and the WHAMR fp32 measures RTF 7.4 at two threads, too slow, so the shipped model is the hosted WSJ0-2mix quantization. sample-overlap.wav (man 0.4/woman 0.8, 2.0 s overlap): max overlap 20/23 (87%) overall and 2/4 (50%) in the patch; separated 22/23 (96%) and 3/4 (75%), patch 3.7 s (RTF 1.9), peak RSS 646 MB. KEYS stays wrong: the recognizer's timestamp for a garbled word does not land on the voice that produced it. Probe just android separator-probe (log var/separator-probe.log), docs/android-overlap.md, just check green.],
)

== AS-IS

A word inside an overlapped region takes the color of the run that covers
it most (`speakerAt` in `Diarization.kt`). SepFormer-WHAMR int8 separates a
short overlap patch at +10.4 dB SI-SNRi and runs at RTF ~2.1 with 210 MB
peak RSS on the Honor (spike `spike-an-offline-separator-for-overlapped-speech`),
but nothing in the app uses it.


== TO-BE

When two runs cover a word, the app separates a short patch around the
overlap, embeds each stream through the existing extractor, matches them
to the session book, and colors the word by the stream that carries it.
No overlap means no extra cost, and the live path is untouched.


== Plan

+ Add the int8 ONNX to the catalog as an optional download (Apache-2.0,
  pinned URL and hash) behind a Settings switch that names the RAM and
  latency cost.
+ Wire the pass into `Diarization.kt`: detect the overlap, cut a ~2 s
  patch, separate, embed both streams, match the session book, recolor.
+ Probe it on the synthetic overlap fixture: attribution accuracy against
  the `.turns` table, per-word latency, peak RSS.
+ Update `docs/android-diarization.md` and its measurement table.


== Acceptance

+ The overlap fixture's words get the right speaker from the separated
  streams, measured by the probe.
+ The switch is off by default, the cost is named in Settings, and the
  streaming path is unchanged when it is off.
+ `just check` is green.


== Non-goals

- Live separation.
- Separating the whole 20 s diarization window; memory grows with length.
- More than two overlapping speakers.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/
- docs/android-diarization.md


== Risks

- The synthetic fixture is TTS; real overlap may separate worse.
- A wrong separation can color a word worse than today's max-overlap
  guess, so the fallback must stay.
- RTF 2.1 means colors arrive seconds after the segment ends.

