#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the speaker book and embedding aggregation",
  priority: 7,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[Shipped the clean book rule (match or new, no weak-join band), per-run embedding averaging, and the dominant-speaker gap fallback. The reported English merge was the 0.25 floor: on the Honor the mixed en/ru fixture (aiden/ryan TTS) went from 72.6% to 100% with all three installed engines (CAM++ 0.050 RTF, ERes2Net 0.131, WeSpeaker 0.135), and en+zh stays 66/66. Per-segment confidence was tried with computeConfidence=true and dropped: sherpa reports -2.0 for every segment, so the book decides on similarity alone. Added the two-en-ru fixture to say.sh and DIARIZE\_FIXTURE to the probe. Fixtures are TTS voices; human-speech tuning stays with the measurement task.],
  links: related(
    "improve-diarization-quality.typ",
  )[child of the diarization quality umbrella]
    + depends-on("add-diarization-engine-choice.typ"),
)

== AS-IS

`SpeakerBook` joins any embedding at or above a 0.25 cosine floor, so
different voices merge into speaker 1; `embeddingFor` concatenates up to
6 s of disjoint runs into one clip, smearing the voice; the clustering
threshold 0.5 is tuned on a Chinese clip; words in a gap stay unlabeled;
per-segment confidence is never requested.


== TO-BE

Each run is embedded separately, L2-normalized and averaged, the way
sherpa's own speaker manager aggregates. A new speaker appears only when
the best match is below the bundle's `match` threshold; the weak-join
floor is gone, and with it the merge that made English voices share
speaker 1. Words in a gap take the segment's dominant speaker instead of
staying unlabeled. Per-segment confidence was investigated and dropped:
with `computeConfidence = true` sherpa reports a sentinel (-2.0) for every
segment, so the book decides on similarity alone.


== Plan

+ Embed each run (bounded to the longest few) and average the normalized
  vectors; tests assert the average and the bound.
+ Inject the per-bundle thresholds, drop the floor, and keep the
  alternating-voice stability and cap tests green.
+ Add the dominant-speaker fallback for gap words with tests; log the
  confidence, find it unusable, and leave the book on similarity alone.
+ Add the mixed English/Russian fixture to `scripts/say.sh` so the merge
  can be reproduced, and let the probe take it through
  `DIARIZE_FIXTURE`.


== Acceptance

+ On the Honor, the mixed en/ru fixture yields two stable speakers where
  the old build merged them; JVM tests cover averaging, thresholds and the
  gap fallback.


== Non-goals

- Changing which bundles exist (sibling task); the constants here become
  per-bundle keys there.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/assets/model-catalog.txt
- android/app/src/test/java/com/blustroke/app/DiarizationTest.kt
- android/app/src/test/java/com/blustroke/app/ModelCatalogTest.kt
- scripts/say.sh
- scripts/android-diarization-probe.sh
- docs/android-diarization.md


== Risks

- The match threshold is still model-specific; the measurement pass tunes
  it per bundle.
- Both fixtures are TTS voices; the fix is validated on them, not on human
  speech, which the measurement task owns.

