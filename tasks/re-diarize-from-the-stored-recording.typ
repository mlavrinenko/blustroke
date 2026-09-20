#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Re-diarize from the stored recording",
  priority: 6,
  tags: ("android", "diarization", "sessions"),
  status: accepted(2026, 9, 20),
  links: related(
    "record-and-reopen-dictation-sessions.typ",
  )[child of the session storage umbrella],
)

== AS-IS

**Re-diarize…** runs the ten-minute in-memory `SessionAudio` through the
engine's global clustering; a longer session keeps its old labels before
the cut.


== TO-BE

Re-diarization reads the stored PCM and covers the whole session: one
global pass when it fits the RAM budget, otherwise consecutive windows
through the session book. Progress is shown and a Clear or Stop cancels.


== Plan

+ Read the session file through `SessionStore` (chunked, 16-bit to float).
+ Choose the whole-file pass when the float copy fits the RAM gate, else
  run 20-30 s windows through the book, reusing `labelAll`.
+ Remove `SessionAudio` and the ten-minute constant; point the service's
  re-diarize at the file.
+ Test the size decision and the windowed relabel; measure on the Honor.


== Acceptance

+ A session longer than ten minutes is relabeled end to end.
+ Peak RAM stays bounded on the windowed path and one pass is used for a
  small session.
+ The documented RTF matches a reproduced run.


== Non-goals

- Re-running the recognizer on stored audio.


== Files

- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- docs/android-diarization.md


== Risks

- Windowed relabeling can differ from one global pass; document the
  quality trade.

