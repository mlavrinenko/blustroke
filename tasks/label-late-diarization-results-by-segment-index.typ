#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Label late diarization results by segment index",
  priority: 5,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[Ledger keeps one entry per segment, keyed by the pass index; only Undo/Clear move the generation. Tests pin a slow pass reporting after a newer submission; Honor probe on the en/ru fixture shows no drop and 100% labels with CAM++ and ERes2Net. A genuine on-device late pass cannot be forced: every pass finishes well inside the inter-segment gap (CAM++ 0.28-0.87 s, ERes2Net 0.71-2.23 s).],
  links: related(
    "improve-diarization-quality.typ",
  )[child of the diarization quality umbrella],
)

== AS-IS

The ledger keeps only the last segment; a pass that finishes after the
next endpoint is refused (`label` checks `index != lastIndex`) and the
service logs "diarization: dropped; the next utterance already started".
`DiarizationPass.submit` also supersedes an in-flight pass with a newer
sequence, so a slow pass can be replaced before it ever reports.


== TO-BE

The ledger keeps every segment with its index and base; a late pass labels
its own segment and the bus words update in place. Only Clear and Undo
invalidate pending passes (a generation counter), never a newer segment.


== Plan

+ Refactor WordLedger to a list of segments; `label(index, runs)` finds
  the segment by index and relabels its committed words.
+ SherpaSession exposes `labelSegment(index, runs)`; the service applies
  labels by index and keeps the words trimmed to the display.
+ DiarizationPass keeps the generation counter only for invalidate/reset;
  a newer submission no longer cancels an older one; tests cover a late
  pass for segment 0 after segment 1 has committed.


== Acceptance

+ Tests pin the ordering: a slow pass still reports its own segment after a
  newer submission, and a reset refuses a pending pass.
+ A two-segment probe on the Honor (en/ru fixture, CAM++ and ERes2Net) shows
  no "dropped" line and 100% word labels.


== Non-goals

- Re-diarizing the whole session (sibling task).


== Files

- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/WordTimelineTest.kt
- android/app/src/test/java/com/blustroke/app/DiarizationPassTest.kt


== Risks

- Undo truncates the transcript, so segment indices and the ledger must
  stay in step when words are removed.

