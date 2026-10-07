#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Retire the second pass",
  priority: 5,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    10,
    7,
  )[SecondPass.kt, SecondPassTest.kt and docs/android-two-pass.md deleted; OfflineDecoder/OfflineResult moved into OfflineSession.kt; ModelMode.TWO\_PASS renamed OFFLINE and the catalog token 2pass -> offline (five entries plus header comments); the service's second-pass wiring, LinkSession.holdRevision/revisionHeld/revise, WarmModels.SecondPassKey and its slot, StartupTiming's second parameter, Device.secondPassEligible/resolveSecondPassModel, DiarizationPrefs's second model, the row/screen/brand-bar fields and the twopass probe extra are gone; SessionJson no longer writes secondPass and still reads and drops the stale key, pinned by SessionStoreTest 'a sidecar carrying the retired secondPass setting still opens'; strings removed in all three locales with model\_mode\_offline added; just android test, just check and just fix-check green with every gate rule fresh; outdatty.lock re-confirmed android-build.],
  links: parent("drop-the-second-pass-and-let-any-model-dictate.typ")
    + depends-on("build-the-offline-decode-queue.typ"),
)

== AS-IS

A global `secondPassId` names an offline entry that re-recognizes each
streaming endpoint: `ModelPrefs` stores it, `DictationService` builds a
`SecondPass` and rewrites the typed draft through `applyRevision` while the
link holds it open (`LinkSession.holdRevision`/`revisionHeld`/`revise`),
`WarmModels` keeps a second warm slot, the models screen draws a second
radio per row, the brand bar an `x2` badge, and `DiarizationPrefs` estimates
RAM for both models. The WAV probe has a `twopass` extra to run one, and
`docs/android-two-pass.md` documents the mode.


== TO-BE

There is no second pass: one selected model is the whole story, and the
offline engine that later replaces it is the next task. `ModelChoice` carries
only `activeId`, the decoding mode and the segment cap; `StartupTiming`
keys a start by one model; `WarmModels` holds one streaming slot;
`LinkSession` only commits a typed segment (no held-revision state);
`estimatedDiarizationRssMb` takes the one active model; the model row draws
the active radio alone and an offline entry simply has no radio until the
engine task; the brand bar carries one name and no badge. `OfflineDecoder`
and `OfflineResult` move out of `SecondPass.kt` into `OfflineSession.kt`,
their natural home. Session JSON stops writing `secondPass` and reads the
stale field only to drop it, so an old session still loads. `SecondPass`,
`SecondPassTest`, its helpers, strings and probe extras are deleted;
`docs/android-two-pass.md` is retired and `docs/android-accuracy.md`,
`docs/android-sessions.md`, `android/README.md` and `ROADMAP.md` describe the
state without it.


== Plan

+ Collapse `ModelChoice`/`ModelPrefs` to `activeId` and the cap; drop
  `secondPassId` from `SessionSettings` and `SessionJson.writes`, keeping the
  read of the stale key mapped to nothing; update `SessionJsonTest`.
+ Remove the service's second-pass wiring: field, key, `planSecondPass`,
  `buildSecondPass`, `applyRevision`, the `hold`/`commandFired` branch, the
  `invalidate` calls and the startup blend's second id; drop
  `LinkSession.holdRevision`/`revisionHeld`/`revise` and the
  `awaitingRevision` state, keeping `commit`.
+ Remove `WarmModels.SecondPassKey` and its slot, `StartupTiming`'s second
  parameter, `secondPassEligible`/`resolveSecondPassModel`, the row/screen/
  brand-bar parameters and the `models_second_pass*`/`brand_second_pass_badge`
  strings (all three locales), and the `second_pass_model` seed in
  `scripts/android-screens.sh`; drop `--es twopass` from the probe scripts.
  + Delete `SecondPass.kt` and `SecondPassTest.kt`; move `OfflineDecoder` and
    `OfflineResult` into `OfflineSession.kt`; fold the probe's useful
    measurement path into the streaming probe or drop it with the mode; retire
    `docs/android-two-pass.md` and update the docs and `ROADMAP.md`.
+ Run `just android test`, `just android check` and `just fix-check`.


== Acceptance

+ No second-pass reference remains in Kotlin, resources, scripts or the
  Justfile outside `SessionJson`'s stale-field parse; `CHANGELOG.md` history
  is left alone.
+ An old session whose meta carries `secondPass` opens and continues.
+ Streaming dictation, the WAV probe and diarization measurements are
  unchanged; `just android test`, `just android check` and `just fix-check`
  are green.


== Non-goals

- Making an offline entry selectable as the engine.
- Rewriting historical CHANGELOG entries.


== Files

- android/app/src/main/java/com/blustroke/app/SecondPass.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ModelPrefs.kt
- android/app/src/main/java/com/blustroke/app/WarmModels.kt
- android/app/src/main/java/com/blustroke/app/FrameTransport.kt
- android/app/src/main/java/com/blustroke/app/SessionJson.kt
- android/app/src/main/java/com/blustroke/app/Device.kt
- android/app/src/main/java/com/blustroke/app/ui/
- docs/android-two-pass.md


== Risks

- The `twopass` probe is the only offline-model measurement today; removing
  it leaves the catalog reference as the row's number until the engine
  records its own decode, which is the next task's job.
- A missed reference fails compilation loudly; a missed doc reference
  silently lies, so grep all three locales and `docs/`.

