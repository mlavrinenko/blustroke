#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Keep the recognizer in memory across Listen sessions",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
)

== AS-IS

Every Listen start builds the model again: `runSession` calls
`SherpaSession.build` (and `SecondPass.build` when the second pass is on),
and the worker's end releases both when the session ends. Stop then Listen
on the same untouched model therefore repeats the whole load, a minute of
Starting for the larger catalog entries, and there is no way to keep or drop
that memory by hand.


== TO-BE

The last built pair stays in the process between sessions. One `WarmSlot`
holds the streaming recognizer, keyed by model id, decoding and hotwords;
another holds the second pass, keyed by model id and language hint. Listen
with the same key reuses the held recognizer, resetting its stream, so
Starting is short; Listen with a different model releases the old pair
before building the new one, so only one pair is ever resident and a model
is dropped exactly when the user listens with another. The Dictate overflow
gains "Unload model from memory", enabled only while a model is held and no
session is live, releasing both. The service publishes `modelHeld` on
`DictationBus`. A reused session does not feed `StartupTiming`, whose
number must keep predicting a cold load.


== Plan

+ Add `WarmModels` with its two typed slots and keys, pinned by JVM tests
  for reuse, mismatch eviction and clear.
+ Route the service through the slots: hold on a normal end, release on a
  crash, reset on reuse, skip the timing record on reuse.
+ Add `ACTION_UNLOAD`, `modelHeld` on the bus, `unloadEnabled` and the
  overflow item, with a DictateState test.
+ Add the locale strings, update android/README.md, run the gates.


== Acceptance

+ Stop then Listen on the same model logs reuse and skips
  `SherpaSession.build`; dictation streams again.
+ Listen with another model releases the old pair before the new build.
+ The overflow item drops both held recognizers; it is disabled while
  Starting or Listening.
+ just android-test, just android-check and just check are green.


== Non-goals

- Surviving process death: with no foreground service while idle the OS may
  reclaim the process, and the next Listen is cold again.
- More than one model resident.
- A model-memory control anywhere but the Dictate overflow.


== Files

- android/app/src/main/java/com/blustroke/app/WarmModels.kt (new)
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/test/java/com/blustroke/app/WarmModelsTest.kt (new)
- android/app/src/test/java/com/blustroke/app/ui/dictate/DictateStateTest.kt
- android/README.md


== Risks

- Holding hundreds of MB while idle invites the OS to kill the process;
  the next Listen is then cold, which is honest but invisible.
- A recognizer that failed natively must be released, never held, or a
  broken load is reused forever; the crash path releases.
- A held `SecondPass` keeps its single decode worker alive, and must not be
  closed until eviction or unload, or a later reuse would decode on a dead
  decoder.


== Outcome

- Commit ecb84d3 (the warm hold), with the outdatty `android-build`
  re-confirmation.
- `WarmModels` holds one streaming session (model + decoding + hotwords) and
  one second pass (model + language hint); a matching key is reset and reused,
  a different key releases the old pair before the new build, a crash releases
  instead of holding, and a reused start skips the `StartupTiming` record. The
  service publishes `modelHeld`; the overflow's "Unload model from memory"
  sends `ACTION_UNLOAD` and is enabled only while a model is held and idle.
- `WarmModelsTest` pins reuse, mismatch eviction and clear; `DictateStateTest`
  pins the enable rule. `just android-test`, `just android-check`, `just check`
  and `just fix-check` are green. The on-device warm start is the maintainer's
  to confirm.
