#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Undo the last phrase on the host",
  priority: 5,
  tags: ("android", "proto"),
  status: proposed(2026, 9, 13),
)

== AS-IS

`Clear` on the Dictate screen restarts the session and deliberately leaves
host text alone (`DictationController.kt:637`; string `clear_transcript_note`:
"Cleared here. Text already typed on the PC is kept."). A garbled phrase can
only be removed by hand on the PC. The data needed already exists: a shrinking
snapshot makes the dongle backspace (US), and the phone planner tracks the
strokes it sent (non-US).


== TO-BE

A long-press on the Clear (X) control deletes the current phrase on the host:
the dongle backspaces what it typed for the current segment and the app drops
that segment from its shadow, with haptic feedback and clear label copy. A
tap still clears only the app transcript. One phrase, not the whole session.


== Plan

+ Define "current phrase" at the service: the text since the last finalized
  boundary, or the segment's typed length.
+ US path: send a snapshot with that segment removed and let the dongle's
  diff backspace it.
+ Non-US path: have the planner emit backspaces for the strokes it sent, then
  reset to the boundary.
+ Wire a long-press on Clear (Compose `combinedClickable`) with haptics and
  updated copy; keep tap as today.
+ JVM tests for both paths, then verify on the Honor against a real host.


== Acceptance

+ Long-pressing Clear removes exactly the last phrase from the host and from
  the app shadow; the next dictation starts clean.
+ Tap still leaves host text untouched.
+ Works on both the US snapshot path and the planned non-US path.
+ A failed delete is reported and does not desync the shadow.


== Non-goals

- Multi-level undo, deleting earlier phrases, or editing typed text.


== Files

- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/FrameTransport.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/
- android/proto/src/main/kotlin/com/blustroke/proto/


== Risks

- The "phrase" boundary must match the service's segment model; a wrong split
  deletes one word too many.

