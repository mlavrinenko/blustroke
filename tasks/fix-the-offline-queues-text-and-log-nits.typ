#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the offline queue's text and log nits",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    8,
  )[CJK-aware unit join; one speaker line per window; index KDoc],
)

== AS-IS

The per-unit text join inserts a plain space between units, where a
whole-span sherpa decode removes the space between CJK text. Each split
logs the full `diarization:` speaker line twice per window: once for the
split's `segment` call and once for the window's own pass.
`OfflineSegment.index`'s KDoc calls the field a submission order, but the
queue assigns it at delivery.


== TO-BE

The join inserts a space only when neither side of the boundary is CJK. A
split logs the speaker line once. The KDoc says what the field is.


== Plan

+ Red tests: a CJK-CJK boundary joins without a space; a Latin-CJK
  boundary keeps one.
+ Add the CJK-aware join helper; drop the duplicate log line; fix the
  KDoc.
+ `just fix-check` green.


== Acceptance

+ CJK boundaries join without a space and Latin boundaries with one.
+ One speaker log line per split.
+ `just fix-check` is green.


== Non-goals

- Rewriting the export formats.


== Files

- android/app/src/main/java/com/blustroke/app/OfflineQueue.kt
- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/test/java/com/blustroke/app/OfflineQueueTest.kt


== Risks

- The CJK join changes displayed text: check the four-voice transcript
  test and the sample output.

