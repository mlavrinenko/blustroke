#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Re-diarize the session on demand",
  priority: 5,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[Honor: menu + dialog list the three installed engines; re-diarizing 78.2s of kept audio with CAM++ took 13.5s (RTF 0.17) and applied session labels; the text export showed the new speakers (1,2,3) and the transcript screenshot carried four palette colors. Deviations: the session pass ignores the 2-8 cap (the engine's clustering numbers the speakers), the buffer is bounded at 10 min (~38 MB) and is unit-tested for clear/base; the Clear-release guard cannot be triggered from outside (the action is not exported) so it rests on SessionAudioTest plus the service wiring. The live CAM++ pass oversegmented the noisy 78s capture into six speakers; threshold tuning stays with tasks/measure-the-diarization-bundles-on-the-honor.typ.],
  links: related(
    "improve-diarization-quality.typ",
  )[child of the diarization quality umbrella]
    + depends-on(
      "add-diarization-engine-choice.typ",
      "label-late-diarization-results-by-segment-index.typ",
    ),
)

== AS-IS

Diarization labels only the segment that just closed, one pass at a time,
and the session audio is not retained: only the second pass buffers the
current segment. There is no way to re-run the whole session with more
context or another engine.


== TO-BE

The service keeps the session audio in a bounded buffer while listening.
The Dictate "..." menu gains "Re-diarize..." when diarization is on; a
dialog lists the installed bundles; running one diarizes the whole buffer
with that bundle (its own global clustering, no session book), replaces
every word's speaker, republishes the colored transcript and reports
progress. The buffer is released on Clear and on Stop. The session pass
ignores the session cap: the engine's clustering numbers the session's
speakers, where the cap bounds only the segment book.


== Plan

+ Retain the session audio in the service, bounded by minutes and freed on
  Clear/Stop; unit-test the bound.
+ Run the whole-session pass on the diarization worker with a chosen
  bundle and apply the runs to every word by session time.
+ Add the menu item and the engine dialog with strings in en, ru and zh;
  copy and save keep working on the relabeled transcript.


== Acceptance

+ On the Honor a 30 s session re-diarized with a second bundle recolors
  all words and the JSON export shows the new speakers; Clear releases the
  buffer.


== Non-goals

- Automatic re-diarization on Stop; this is an explicit menu action.


== Files

- android/app/src/main/java/com/blustroke/app/SessionAudio.kt (new)
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/res/values/strings.xml
- docs/android-diarization.md, android/README.md, CHANGELOG.md, ROADMAP.md


== Risks

- A long session costs seconds of CPU and a chunk of RAM; the bound and
  the progress copy must make that visible. Measured on the Honor: 78 s of
  kept audio re-diarized in 13.5 s (RTF 0.17) with CAM++.
- The chosen engine's clustering can oversegment a noisy session; that is
  the engine's tuning, owned by
  `tasks/measure-the-diarization-bundles-on-the-honor.typ`.

