#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Drop the second pass and let any model dictate",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    7,
  )[All three phases landed: build-the-offline-decode-queue, retire-the-second-pass and dictate-with-an-offline-engine. One model backs dictation, the second pass is gone, and an offline family decodes silero-VAD windows in order, typing each as its decode returns; the Honor ran a fast (Whisper base.en, RTF 0.30) and a slower-than-real-time model (Whisper small, RTF 1.21) with the backlog drained and the text diarized. Doc and ROADMAP claims were updated by the phases.],
  links: depends-on(
    "make-the-maximum-segment-length-configurable.typ",
    "record-measured-rtf-per-model-on-this-phone.typ",
  )
    + depends-on("spike-target-speaker-asr-for-overlapped-speech.typ"),
)

== AS-IS

`DictationService` builds a streaming recognizer plus, when `secondPassId`
names an offline entry, a `SecondPass` that buffers each segment, re-decodes
it on its worker and rewrites the typed draft only while the link still holds
it (`applyRevision`); a late pass is dropped. Offline entries cannot be the
engine, the session JSON records `secondPass`, and the warm set holds both
recognizers.


== TO-BE

One engine: the selected catalog entry. A streaming family behaves as today.
An offline family gets pause-delimited segments (VAD, or the configured cap)
and decodes them FIFO on one worker, typing each result the moment it
returns; a backlog may trail the speech. `SecondPass`, `secondPassId`, the
session's `secondPass` field, the x2 badge and the second-pass radio are
removed, and one recognizer stays warm.


== Plan

+ Collapse `ModelChoice` to one id; delete `secondPassId`, and parse the stale
  session `secondPass` field only to drop it. No promotion: the old second-pass
  choice does not become the engine.
+ Build the engine by family in the service; give the offline path silero VAD
  boundaries (the pinned 0.6 MB model the diarizer already runs) or the
  configured cap, and a serial decode queue, backed by the session recording,
  that types results in order and shows the backlog.
+ Recognize commands in any engine's text, cut them and execute them.
+ Keep the diarization pass fed by the audio path and attach its labels to the
  decoded spans; the detailed work is its own phase.
+ Update the models screen, brand bar, dictation header and the diarization
  RSS estimate to one model; delete `SecondPass`.
+ Update ROADMAP.md, retire docs/android-two-pass.md, and update
  android/README.md and docs/android-accuracy.md.


== Acceptance

+ Selecting an offline model makes it the engine; the sample's text reaches
  the host when the decode returns.
+ A streaming model still dictates live, unchanged.
+ A fixture crossing several VAD windows decodes without losing or duplicating
  a boundary word when the windows are joined.
+ Commands fire from an offline engine's text exactly as from a streaming one.
+ With an offline engine the session still diarizes and labels reach the text.
+ A decode slower than real time never loses audio and the backlog is visible
  while it drains.
+ No second-pass reference remains outside the stale-JSON parse.
+ `just check`, `just android check` and `just fix-check` are green.


== Invariants

- Live dictation with a streaming model, including the dongle snapshot diff
  and undo, is unchanged.
- A failed offline decode never stops dictation: it logs and the segment is
  skipped.
- Session recording stays independent of the engine choice.


== Non-goals

- Streaming partials from offline models.
- Changing what the dongle types.


== Files

- android/app/src/main/java/com/blustroke/app/
- android/app/src/main/java/com/blustroke/app/ui/
- android/app/src/test/java/com/blustroke/app/
- android/README.md
- docs/android-two-pass.md
- docs/android-accuracy.md
- ROADMAP.md


== Risks

- Commands now fire when a window is typed, which can be seconds late; the
  ordering rules must keep them from firing twice or out of order.
- Undo deletes the last typed phrase on the Dictate screen
  (`DictationController.undoTranscript`, `DictateScreen.kt:719`); with a
  backlog it must mark the queue so the phrase is not retyped.

