#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the speaker book and embedding aggregation",
  priority: 7,
  tags: ("android", "stt", "diarization"),
  status: accepted(2026, 9, 20),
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
floor is gone. Clustering confidence is requested and a low-confidence run
does not invent a speaker. Words in a gap take the segment's dominant
speaker instead of staying unlabeled.


== Plan

+ Embed each run (bounded to the longest few) and average the normalized
  vectors; tests assert the average and the bound.
+ Inject the per-bundle thresholds, drop the floor, and keep the
  alternating-voice stability and cap tests green.
+ Set `computeConfidence = true`, use confidence when absorbing into the
  book, and add the dominant-speaker fallback for gap words with tests.


== Acceptance

+ On the Honor, the mixed en/ru fixture yields two stable speakers where
  the old build merged them; JVM tests cover averaging, thresholds and the
  gap fallback.


== Non-goals

- Changing which bundles exist (sibling task); the constants here become
  per-bundle keys there.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/test/java/com/blustroke/app/DiarizationTest.kt


== Risks

- The match threshold is still model-specific; the measurement pass tunes
  it per bundle.

