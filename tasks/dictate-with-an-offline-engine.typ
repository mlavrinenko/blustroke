#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Dictate with an offline engine",
  priority: 6,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    7,
  )[Any installed entry is the engine now: OfflineEngineSession cuts silero-VAD windows, decodes them in order through the recording-backed queue and returns each as an endpoint step, so commands, typing, diarization and the session save ride the existing path; ModelChoice has one id and the models screen one radio. Device (Honor BMH-AN10): whisper-base-en-int8 decoded sample.wav in two windows at RTF 0.30, 497 MB peak RSS; whisper-small-multi-int8 decoded sample-ru.wav at RTF 1.21, 958 MB, a 4.1 s backlog drained with no audio lost; the service ran the offline engine over speaker playback and diarized the result, and T-one streaming was unchanged. 591 JVM tests, just android test, just check and just fix-check green. No dongle attached, so host typing was not re-verified.],
  links: parent("drop-the-second-pass-and-let-any-model-dictate.typ")
    + depends-on(
      "build-the-offline-decode-queue.typ",
      "retire-the-second-pass.typ",
    ),
)

== AS-IS

The live engine is always a streaming entry: `resolveDictationModel` filters
`isStreaming`, `DictationService` builds `SherpaSession` and calls
`session.feed(chunk)` for the whole session, and an offline catalog entry has
no radio on the models screen. The offline decode queue
(`build-the-offline-decode-queue`) can segment and decode windows but nothing
drives it, and the diarizer's per-segment pass is submitted from the
streaming endpoint.


== TO-BE

Any installed catalog entry may be the engine, and its family decides the
mode: a streaming family behaves exactly as today, an offline family runs the
mic through `SpeechSegmenter`+`OfflineQueue`. Each decoded window commits its
text and words to the engine's ledger and surfaces as one endpoint step, so
the existing finalized-segment path types it in order, commands are matched,
stripped and fired from the decoded text, and the diarizer's per-segment pass
labels the window's span (the detailed attribution stays
`diarize-transcripts-from-any-engine`). A failed decode logs and skips its
window; a decode slower than real time loses no audio, the backlog is visible
on Dictate while it drains, and the engine is held warm like the streaming
one. Recording, pause/resume, Clear/Undo, seed-after-restart and the link
gate all work with either engine.


== Plan

+ Add an `EngineSession` seam that `SherpaSession` implements and
  `OfflineEngineSession` (new) satisfies: `feed`, `sessionSeconds`,
  `display`/`displayWords`, `labelSegment`/`labelLive`/`relabelSession`,
  `reset`/`discardSegment`/`seed`/`finish`/`release`, plus
  `pendingSeconds()`; `feed` returns a `Recognition` with `endpoint = true`
  when a decode result is drained, and the engine takes an `onSegmentStart`
  callback that fixes `SegmentGate` eligibility at each window's start.
+ Build by family in `runSession`; add a recording-backed `SpanAudio` (flush
  the `SessionWriter`, read the span's PCM range) with held samples as the
  recording-off fallback; hold/close the offline engine in `WarmModels`
  under its own key (model, language, cap).
+ Let `resolveDictationModel` return any installed entry; mark offline
  entries selectable on the models screen and show the backlog
  (`pendingSeconds`) on Dictate while it drains.
+ Pin silero VAD to each offline entry as a catalog file (the same URL and
  sha the diarization bundles already use), so an offline engine needs no
  diarization download; `OfflineEngineSession` builds the detector from it
  and falls back to the cap when it is absent.
+ JVM tests for `OfflineEngineSession`'s ledger, ordering and eligibility
  seam; device-check the sample with `just android probe` and a slow offline
  model (Whisper base) to watch the backlog drain; verify commands and
  labels on the device.
+ Update `android/README.md`, `docs/android-accuracy.md` and `ROADMAP.md`.


== Acceptance

+ Selecting an offline entry makes it the engine: the sample's text reaches
  the host when the decode returns.
+ A streaming model dictates live exactly as today.
+ A fixture crossing several VAD windows decodes with no boundary word lost
  or duplicated; commands fire from the decoded text as from a streaming one;
  diarization labels reach an offline engine's words.
+ A decode slower than real time loses no audio and the backlog is visible
  while it drains; a failed decode never stops dictation.
+ Session recording, pause/resume, Clear and Undo behave as with a streaming
  engine.
+ `just android test`, `just android check` and `just fix-check` are green.


== Non-goals

- Streaming partials from an offline model.
- Attributing words inside a true overlap; that is
  `diarize-transcripts-from-any-engine`.
- Batch-transcribing a stored session.


== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/OfflineEngineSession.kt (new)
- android/app/src/main/java/com/blustroke/app/WarmModels.kt
- android/app/src/main/java/com/blustroke/app/Device.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/
- android/app/src/main/java/com/blustroke/app/ui/models/
- android/app/src/main/assets/model-catalog.txt


== Risks

- The VAD seam and the recording slicer are the two new failure points: a
  stale flush loses words, an unchecked read decodes garbage; both need a
  test and a device run.
- A slow model makes the transcript trail the speech; the queue must type in
  order and never let a late window rewrite an earlier one.
- An offline engine needs the session recording; with recording off the
  queue holds spans in memory, so the backlog is bounded by the phone, not
  the disk.

