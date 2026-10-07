#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Color overlapped words from separated streams",
  priority: 6,
  tags: ("android", "stt", "diarization"),
  status: proposed(2026, 10, 7),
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

