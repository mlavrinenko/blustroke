#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Diarize transcripts from any engine",
  priority: 5,
  tags: ("android", "stt", "diarization"),
  status: proposed(2026, 9, 30),
  links: depends-on("drop-the-second-pass-and-let-any-model-dictate.typ"),
)

== AS-IS

Diarization rides the streaming session: the live layer labels the streaming
words as they arrive, and the final pass colors segments from the session
audio. An engine that reports no token times yields `OfflineResult.words`
empty, and an offline-only engine has no streaming words at all, so there is
nothing for the labels to attach to.


== TO-BE

Any engine's transcript is diarized. The diarizer keeps working from the
session audio, independent of the recognizer, and its speaker runs attach to
whatever text the engine produced. An engine that reports token times colors
words as today; one that does not labels the decoded span (the window or
pause-delimited utterance) and the UI says so.


== Plan

+ Feed the diarizer from the engine-independent audio path and map its runs
  onto the text the engine produced.
+ Prefer token times when the engine reports them; fall back to span labels.
+ Surface the fallback in the session UI and the export, and pin the mapping
  with JVM tests.
+ Re-run the diarization probe and the offline A/B on the Honor.


== Acceptance

+ A session with an offline engine shows speaker labels on its transcript.
+ A model without token times labels spans instead of dropping the
  diarization.
+ `just android check` and `just fix-check` are green.


== Non-goals

- Word-level timestamps from a model that does not report them.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/ui/sessions/
- docs/android-diarization.md


== Risks

- none
