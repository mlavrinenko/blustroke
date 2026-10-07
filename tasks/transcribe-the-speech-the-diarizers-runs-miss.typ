#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Transcribe the speech the diarizer's runs miss",
  priority: 3,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    8,
  )[gap speech decodes as null-speaker units; silent stretches skipped],
)

== AS-IS

`OfflineQueue.transcribe` decodes the diarizer's runs only: `decodeUnits`
makes no unit for audio no run covers, and the whole-span fallback fires
only when the unit list is empty. For a decoder without token times
(Whisper, Moonshine, Qwen3-ASR), a short utterance below the diarizer's
`min_duration_on` (0.2 s), or speech the pyannote segmentation misses, is
absent from the transcript whenever any other run exists. The token-time
path is unaffected: its words come from token times.


== TO-BE

Uncovered audio is transcribed too, without decoding silence. A stretch no
run covers is decoded as a null-speaker unit when the bundle's silero VAD
calls it speech, so a short interjection between two turns reaches the
transcript with no speaker and no overlap mark; a silent stretch stays
skipped. A bundle with no VAD keeps today's runs-only behavior.


== Plan

+ Red test at the pass level: a fake diarizer whose `segment` reports two
  runs and a speech region between them; the queue decodes the region as
  its own unit.
+ Expose the VAD's speech regions over a span (a default method on
  `Diarizer`, implemented by the real pass with its loaded VAD), subtract
  the runs, and return the uncovered regions as null-speaker runs from
  `segment` so `decodeUnits` reads them.
+ Pin the silent-gap case (no decode, no word) and the no-VAD case.
+ `just fix-check` green.


== Acceptance

+ A sub-`min_duration_on` utterance between two runs appears in the
  transcript, unlabelled and not overlap.
+ A silent gap produces no decode and no word.
+ A bundle with no VAD behaves as before.
+ `just fix-check` is green.


== Non-goals

- Speaker attribution for the gap speech: it stays unlabelled, never
  guessed.
- The token-time path.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/OfflineQueue.kt
- android/app/src/test/java/com/blustroke/app/DiarizationPassTest.kt
- android/app/src/test/java/com/blustroke/app/OfflineQueueTest.kt


== Risks

- The VAD is a native sherpa object, so its span extraction is not
  JVM-testable; keep it thin and test the queue and pass around a fake.
- A gap unit is decoded by the same model; its text must be trimmed and
  dropped when empty.

