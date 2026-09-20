#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Label late diarization results by segment index",
  priority: 5,
  tags: ("android", "stt", "diarization"),
  status: accepted(2026, 9, 20),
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

+ A two-segment probe on the Honor shows no "dropped" line and segment 0
  words labeled even when its pass finishes after segment 1 ended; tests
  are green.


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

