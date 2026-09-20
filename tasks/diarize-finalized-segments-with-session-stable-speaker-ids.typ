#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Diarize finalized segments with session-stable speaker IDs",
  priority: 6,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[engine, pass and ledger landed; two-speaker and single-voice clips verified on the Honor (RTF 0.25). Deviations: the session speaker set is a pure cosine book rather than the vendored SpeakerEmbeddingManager, because the stability rules must be JVM-testable; a TTS two-voice fixture failed to split (same-engine voices embed too similarly), so the measurement task should use a real multi-speaker clip. Threshold tuning on human speech is the measurement task's.],
  links: depends-on(
    "carry-word-timestamps-from-the-recognizer-into-the-transcript.typ",
    "add-the-diarization-models-and-a-diarization-settings-section.typ",
  )
    + related(
      "add-opt-in-speaker-diarization.typ",
    )[child of the diarization umbrella]
    + related(
      "add-a-two-pass-stt-mode.typ",
    )[same offline segment pass, executor and warm slot pattern],
)

== AS-IS

No app code touches `OfflineSpeakerDiarization` or `SpeakerEmbeddingExtractor`;
the vendored Kotlin classes and their JNI are unused. The service keeps
segment PCM only while the second pass is on, and one worker serializes
offline decodes. Clustering inside one `process` call only sees that call's
audio, so a per-segment run would renumber speakers every time.

== TO-BE

With diarization on, each finalized segment is diarized on the offline
worker: pyannote segmentation produces local speaker runs, the word timeline
is labelled by overlap, and each local speaker is embedded and matched
against session centroids in `SpeakerEmbeddingManager`, so names stay stable
from Speaker 1 up to the configured cap. Labels publish on the bus when they
land; transcript text and the dongle path are untouched. Clear starts a
fresh speaker set, Undo drops a segment's labels, a second-pass rewrite
re-aligns the revised words to the same time intervals, and a failed or
missing model logs once and leaves words unlabelled.

== Plan

+ Add a `Diarization` wrapper over the vendored classes: build from catalog
  paths, `process(samples)`, close, and keep it warm beside the second pass
  with a third `WarmModels` slot and release on unload or model switch.
+ Write alignment and global matching as pure functions with tests: word to
  run by maximum overlap, embedding match or add against centroids, nearest
  speaker when the cap is reached, and no new speaker on a weak match.
+ Retain the current segment PCM whenever diarization is on and submit it at
  each endpoint on the existing offline executor; publish per-segment labels
  on the bus and drop a late result after Clear.
+ Verify on the Honor with a synthetic two-voice clip: two speakers and
  rapid turns are labelled, and a single-voice clip stays one speaker.

== Acceptance

+ A two-voice synthetic segment reports two speakers and labels every word;
  a single-voice segment reports one.
+ Speaker numbers stay stable across ten alternating segments; beyond the
  cap a new voice matches its nearest speaker instead of inventing one.
+ With diarization off the app is bit-identical to today; with it on typing
  never waits for the diarizer; `just android test` is green.

== Non-goals

- Live colors (proposed follow-up).
- Overlap detection and whole-session re-diarization.
- Touching the wire protocol or the firmware.

== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt (new)
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/WarmModels.kt
- android/app/src/test/java/com/blustroke/app/

== Risks

- A single-speaker 10 s segment can over-split at the default threshold;
  tune `min_duration_on`, `min_duration_off` and the clustering threshold on
  synthetic audio and record the chosen values.
- Segments shorter than the model window need padding or a skip, like the
  second pass does.
- Centroid matching must use embeddings, because the diarizer's own labels
  are local to each call.
