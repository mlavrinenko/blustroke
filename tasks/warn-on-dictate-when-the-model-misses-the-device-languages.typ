#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Warn on Dictate when the model misses the device languages",
  priority: 5,
  tags: (),
  status: done(
    2026,
    9,
    18,
  )[warning row implemented and visually reviewed on the phone],
)

== AS-IS

The Models screen shows a mismatch on the active row and the device switch
warns before it happens, but the Dictate screen, where dictation actually
runs, stays silent: a user whose active model does not recognize the active
device's languages sees the model and device in the header and nothing else.


== TO-BE

A compact warning row under the controls row appears only when the active
model does not recognize some language the active device derives. It names
the model and the missed languages, pairs the warning colour with a glyph,
and taps through to the Models destination so the fix is one gesture away.
The header keeps showing the device and the model pair, and no other control
moves.


== Plan

- Add a pure helper that returns the missed languages for a device and the
  active model, with a JVM test.
- Render the row in DictateScreen, and pass an onOpenModels callback from
  AppShell so the tap selects the Models destination.
- Add the strings to all three locales; just fmt-kotlin, just lint-kotlin,
  just android-test and just check pass.


== Acceptance

- The row is absent when the model covers every derived language or no
  device is active.
- The row names the missing languages and the model, and tapping it opens
  Models.
- The three locales carry equal key sets and the gates are green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml


== Risks

- Needs the DictationController.active and devices.active values to be
  settled at composition time; both are Compose state already.

