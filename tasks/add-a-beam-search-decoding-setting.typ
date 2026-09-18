#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a beam search decoding setting",
  priority: 6,
  tags: ("android", "stt"),
  status: done(2026, 9, 18)[landed in 69474e8],
)

== AS-IS

- `SherpaSession.build` hardcodes `decodingMethod = "greedy_search"`, so the
  only accuracy lever a user has is a bigger model.
- The vendored API already exposes `decodingMethod` and `maxActivePaths` on
  `OnlineRecognizerConfig`; transducers support `modified_beam_search`, a
  cheap general win (upstream A/B on 2 min of real speech: 23.2% WER greedy
  -> 22.1% with `maxActivePaths = 4`, at ~1.3x wall time, k2-fsa/sherpa-onnx
  issue #3572). CTC families such as T-one cannot use it.


== TO-BE

- A persisted decoding choice for streaming transducers, default greedy:
  `Greedy (fast)` and `Beam (more accurate)`, read when a session starts.
- Beam means `modified_beam_search` with `maxActivePaths = 4`; a live session
  reloads when the choice changes, like a model switch.
- The control is hidden or refused for a resolved model that cannot beam
  (T-one CTC), and the UI says why.
- The RTF, peak RSS and transcript of both modes are measured and recorded,
  and the default follows the measurement rather than the theory.


== Plan

+ Decide the setting's home. It is a phone-side cost/accuracy trade, not a
  per-machine one, so a small global store next to the model choice fits
  better than a profile field; state the pick in the task before coding.
  Check: a JVM test round-trips the store.
+ Pass the choice into `SherpaSession.build` and set `decodingMethod` /
  `maxActivePaths`; keep the role wiring pure and pinned.
  Check: `SherpaSessionTest` shows greedy vs beam for a transducer and greedy
  for T-one.
+ Add the control to Settings (one section, one string block in en/ru/zh) and
  restart a live session when it changes.
  Check: toggling while listening logs a rebuilt recognizer and the transcript
  continues.
+ A/B the shipped int8 English zipformer on the synthetic sample and check
  the #845 caveat (words emitted only under beam on silence).
  Check: RTF, RSS and both transcripts recorded in `docs/android-accuracy.md`
  or the catalog comment.


== Acceptance

+ A JVM test proves the recognizer config switches between `greedy_search`
  and `modified_beam_search` with `maxActivePaths = 4`, and that T-one stays
  greedy.
+ The setting persists, appears once in Settings, and changing it restarts a
  live session without dropping the transcript.
+ Both modes' RTF, RSS and transcripts are recorded, and the shipped default
  is the one the numbers support.
+ No catalog change and no new model download.


== Non-goals

- The offline (2-pass) models' decoding; they have their own configs.
- Lattice rescoring or a language model beyond sherpa's beam search.


== Files

- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/test/java/com/blustroke/app/SherpaSessionTest.kt
- docs/android-accuracy.md


== Risks

- sherpa-onnx issue #845: some transducers emit words only under beam on
  silence; test the shipped zipformer before defaulting to beam.
- Beam costs ~1.3x wall time and more RAM; measure on the Honor before
  shipping it as anything but opt-in.



== Outcome

- Commit 69474e8. Settings -> Decoding persists `greedy`/`beam` in
  `ModelPrefs`; beam builds `modified_beam_search` with `maxActivePaths = 4`
  for a transducer and the card refuses it for T-one, naming the model.
- A live change rebuilds the recognizer and carries the transcript; the WAV
  probe takes `--es decoding beam` (`--es twopass none` keeps the second pass
  out), so both modes were measured on the Honor (BMH-AN10) with the shipped
  int8 English zipformer on the 7.52 s synthetic sample, two runs each: greedy
  RTF 0.107-0.108 / 276-281 MB peak, beam RTF 0.114 / 277-282 MB, identical
  transcripts. Greedy stays the default; docs/android-accuracy.md records both.
- Device checks: toggling greedy<->beam while listening logged
  `recognizer ready in ... (modified_beam_search)` and the transcript survived
  the restart unchanged; the T-one card showed "not a transducer model, so it
  always decodes greedily".
- `just check` green.
