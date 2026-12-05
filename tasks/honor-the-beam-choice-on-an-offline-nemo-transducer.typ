#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Honor the beam choice on an offline NeMo transducer",
  priority: 5,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF still pending],
  links: depends-on("bump-sherpa-onnx-to-2-0-3.typ")[the TDT beam fix]
    + depends-on("add-gigaam-v4-as-an-offline-transducer.typ")[the family]
    + depends-on("add-parakeet-tdt-0-6b-v3.typ")[the second model to compare],
)

== AS-IS

`ModelFamily.canBeam` gates the streaming path only. `SherpaSession.decodingConfig`
turns the user's choice into `OnlineRecognizerConfig.decodingMethod`, and
`DecodingSection` hides the control when the active family cannot beam. The
offline path never reads the choice: `OfflineSession.build` leaves
`OfflineRecognizerConfig.decodingMethod` at its `greedy_search` default, so an
offline entry always decodes greedily. Flipping `canBeam` for
`nemo-transducer` without this change would show a Settings control that
changes nothing.

The bump's v2.0.2 fix is exactly this path — `modified_beam_search` dropped
speech for a NeMo TDT — so until the offline config carries the method, the fix
is unreachable from the app.

== TO-BE

A `nemo-transducer` entry honors the user's beam choice: `greedy_search` when
the setting is greedy, `modified_beam_search` with four active paths when it is
beam, and the Settings control appears for the family. GigaAM and Parakeet are
measured both ways and the doc records which wins.

== Plan

+ Flip `ModelFamily.NEMO_TRANSDUCER.canBeam` to true. `DecodingSection` then
  offers the control for the family with no UI change.
+ Give `OfflineSession.build` a `decoding: DecodingMode = DecodingMode.GREEDY`
  parameter after `languageHint`, and set `decodingMethod` and
  `maxActivePaths` on the `OfflineRecognizerConfig` from it. Reuse
  `SherpaSession.BEAM_PATHS` and the same `family.canBeam` guard, so a
  persisted beam choice cannot reach a family that cannot honor it. Pure, so a
  JVM test pins both arms.
+ Thread it through `OfflineEngineSession.build`, which is the only caller of
  `OfflineSession.build`, and add `decoding` to `WarmModels.OfflineKey`, which
  is `(modelId, languageTag, cap)` today; without it a warm engine built greedy
  is reused after the user picks beam.
+ Pass the choice at the three `OfflineEngineSession.build` call sites:
  `DictationService.kt:920` (the live session, which already has `decoding`),
  `DictationService.kt:1630` in `transcribeStoredSession`, which has none in
  scope and needs `ModelPrefs(this).decoding()`, and
  `DictationController.kt:1637` (the WAV probe, which has
  `decodingProbe ?: prefs.decoding()`).
+ Add the JVM test: greedy stays `greedy_search`, beam becomes
  `modified_beam_search` with four paths, and a family that cannot beam stays
  greedy whatever the setting says.
+ Measure: with GigaAM active, run the WAV probe on `sample-ru.wav` under both
  settings and record `probe_rtf_<id>` and the transcript; repeat with Parakeet
  on `sample.wav`. Beam costs paths, so the RTF is the price and the transcript
  is the gain.
+ Record both in `docs/android-models.md` and in the two entries' comments.

== Acceptance

+ The Settings beam control appears for a `nemo-transducer` entry and the
  decode honors it; a family that cannot beam still refuses it.
+ Greedy and beam RTF and transcripts are recorded for GigaAM and Parakeet.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- Beam for the other offline families; only a transducer has the per-token
  joiner that path needs, which is why `canBeam` is false for them.
- Changing the streaming path, which already honors the choice.
- A per-model beam setting; the choice stays global.

== Files

- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/OfflineEngineSession.kt
- android/app/src/main/java/com/blustroke/app/WarmModels.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/test/java/com/blustroke/app/
- docs/android-models.md

== Risks

- Beam multiplies the decoder's work; on a 0.6B TDT the RTF may double, so the
  measurement decides whether the family defaults to beam or stays greedy.
- `maxActivePaths` is a memory cost as well as a time cost; four is the
  streaming default and the number the bump's fix was tested with.
- A warm engine keyed without the choice would silently keep the old method,
  which is why the key changes in the same commit.
