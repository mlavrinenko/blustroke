#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Drop the second pass and let any model dictate",
  priority: 5,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 30),
  links: depends-on(
    "record-measured-rtf-per-model-on-this-phone.typ",
    "add-the-qwen3-asr-offline-family-and-its-tokenizer-directory.typ",
    "make-the-maximum-segment-length-configurable.typ",
  ),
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

+ Collapse `ModelChoice` to one id; migrate stored preferences and session
  JSON.
+ Build the engine by family in the service; give the offline path silero VAD
  boundaries (the pinned 0.6 MB model the diarizer already runs) or the
  configured cap, and a serial decode queue that types results in order.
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
+ No second-pass reference remains outside the migration.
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

- Commands and undo key off the live segment; the offline engine must define
  their behavior.
- A slow engine's queue must not grow without bound; decide drop or trail.

