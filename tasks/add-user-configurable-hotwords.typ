#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add user-configurable hotwords",
  priority: 5,
  tags: ("android", "stt"),
  status: done(2026, 9, 18)[landed in d6144b0],
  links: depends-on("add-a-beam-search-decoding-setting.typ"),
)

== AS-IS

- The recognizer cannot be biased toward the names and domain words the user
  actually dictates; only the model choice exists.
- sherpa-onnx supports hotwords on streaming transducers through
  `OnlineRecognizer.createStream(hotwords)` and `hotwordsScore` (default
  1.5), both already in the vendored API, but only with
  `modified_beam_search`; CTC models such as T-one ignore them.


== TO-BE

- A per-profile hotword list the user edits in the app: one phrase per line,
  stored like other user content, empty by default.
- The live session creates its stream with the list, so a name the baseline
  hears wrong comes out right; a phrase may carry sherpa's `:score` suffix as
  a power-user escape hatch.
- Hotwords imply beam search for that session (the UI says so and turns it
  on), and the UI states when the active model cannot use them at all.


== Plan

+ Decide ownership: per profile, because profiles already own the language,
  model and layout for one machine, so one host's names never bias another's
  recognizer. Check: a JVM test round-trips the store and drops blanks,
  duplicates and lone `:score` fragments.
+ Add the editor to Settings (add/remove phrases, following the Commands and
  Keys patterns) with strings in en/ru/zh.
  Check: a JVM test covers encode/decode; the screen renders the empty state.
+ Wire the list into the session: join the phrases for
  `createStream(hotwords)`, set `hotwordsScore`, and force
  `modified_beam_search` when the list is non-empty. Check: a JVM test pins
  the config and the stream call for a transducer, and that T-one keeps
  greedy and reports unsupported.
+ A/B on the synthetic sample with a phrase the draft misses (for example a
  product name): record whether it is recognized with the list on and off,
  and whether the score needs tuning. Check: numbers and the transcript pair
  are recorded.


== Acceptance

+ Phrases are editable in the app, persist per profile, and reach the
  recognizer; an empty list leaves decoding exactly as the beam setting says.
+ With a hotword the baseline gets wrong, the corrected phrase is recognized;
  removing it restores the baseline.
+ The UI names unsupported models instead of silently ignoring the list, and
  the default is an empty list (off).
+ The measured before/after transcript and RTF are recorded.


== Non-goals

- Hotwords for the 2-pass models; Whisper, Moonshine and SenseVoice do not
  support them.
- Syncing a word list between hosts; it stays on the phone.


== Files

- android/app/src/main/java/com/blustroke/app/Hotwords.kt
- android/app/src/main/java/com/blustroke/app/HotwordPrefs.kt
- android/app/src/main/java/com/blustroke/app/HotwordController.kt
- android/app/src/main/java/com/blustroke/app/HotwordVocab.kt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/assets/hotwords/
- android/app/src/test/java/com/blustroke/app/HotwordsTest.kt
- docs/android-accuracy.md


== Risks

- Hotwords over-trigger on similar-sounding phrases; keep the list short and
  the score visible in the A/B, and never let a phrase the user did not say
  appear silently.
- A list that silently does nothing because beam is off is worse than no
  list; the coupling must be visible in the UI.


== Outcome

- Commit d6144b0. Profiles have become devices since this task was filed, so
  the list is per device: `HotwordPrefs` stores one entry per device id
  (`hotwords_<id>`), Settings -> Hotwords adds and deletes phrases with the
  optional `:score`, and the pure `Hotwords` model drops blanks, duplicates,
  lone scores and characters the wire cannot carry (JVM tests).
- The engine's encoder needs the model's tokenizer, which the AS-IS missed: a
  transducer catalog entry now names a modeling unit and a vocab asset, and
  `assets/hotwords/` carries `librispeech-500.vocab` and `zh-en-500.vocab`
  exported from the models' own `bpe.model`. `HotwordVocab` materializes the
  asset for the native path and `SherpaSession` uppercases the phrases, builds
  `createStream` with them, forces `modified_beam_search` when the list is not
  empty and leaves an empty list on the Settings -> Decoding choice. CTC and
  2-pass models are refused in the card and logged as ignored.
- A/B on the Honor (BMH-AN10) with the shipped int8 English zipformer and its
  7.52 s synthetic sample (`--es hotwords`, `--es twopass none`): baseline
  "blush stroke", one `BLUSTROKE` hotword "blustroke" at RTF 0.116 / 278-280 MB
  peak RSS against the beam baseline's 0.116 / 276-285 MB; the same hotword
  with the setting on Greedy still logged `modified_beam_search`; removing the
  list restored the baseline. The default score 1.5 needed no tuning.
- Device checks: the card showed the empty state, `For Desk`, the beam note and
  then the stored row; adding while a session listened rebuilt it (`hotwords 1`,
  `(modified_beam_search, hotwords 1)`) and deleting rebuilt it (`hotwords 0`,
  `greedy_search`) with the mic restarted. With T-one active the probe logged
  `hotwords: t-one-ru cannot use them; ignoring 1` and stayed greedy.
- `just check` green.

