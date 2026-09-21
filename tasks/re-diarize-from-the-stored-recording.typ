#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Re-diarize from the stored recording",
  priority: 6,
  tags: ("android", "diarization", "sessions"),
  status: done(
    2026,
    9,
    21,
  )[Re-diarization reads the stored `audio.pcm` through `SessionStore`: when the recording's float copy fits a quarter of the app's heap class and the engine plus the copy fit the RAM gate, one global pass runs; anything larger runs 30 s windows through a fresh engine's session book and applies their union through `labelAll`, so the whole session is covered. The ten-minute `MAX_RE_DIARIZE_SECONDS` refusal is gone; the screen shows a determinate bar for the windows and an indeterminate one for the one pass, and a Stop or New session drops the pass at the next window. Honor, CAM++: a 12 min session ran one pass at RTF 0.31 (144/144 words labelled 0.0–715.5 s, +280 MB peak); a 30 min session ran windows at RTF 0.32 (360/361 words, 0.0–1795.5 s, +241 MB; the extra word is live mic); a heated re-run of the same pass measured RTF 0.97, so the doc records the cool-device figure and the throttle. `just android rediarize-probe [MINUTES] [BUNDLE]` reproduces both. Fixed en route: the labels were saved by re-reading the bus before its posted update landed, so the probe's meta read caught 0 labelled words — `saveSessionMeta` now takes the computed words. `SessionAudio` stays: it is the 20 s rolling window, not the old ten-minute buffer.],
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

