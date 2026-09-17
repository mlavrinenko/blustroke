#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Remove the dead status API from the dictation controller",
  priority: 4,
  tags: (),
  status: done(
    2026,
    9,
    18,
  )[status text functions had no callers; removing them and their strings],
)

== AS-IS

DictationController.statusLine(), nextStep(), describeLink() and
describeBond() have no callers. SettingsScreen owns a private describeBond
of its own, and step_plug, step_searching and step_linked are reachable only
through nextStep(), so a string-usage scan keeps them alive.


== TO-BE

The four functions and the three now-orphan strings are gone. ENGINE stays
(the Dictate status sheet and About show it) and step_firmware_old stays
(FirmwareWarning, Pairing, DongleLink and DictationService use it).


== Plan

- Delete statusLine, nextStep, describeLink and describeBond from
  DictationController.kt.
- Drop step_plug, step_searching and step_linked from the three locales.
- just lint-kotlin, just android-test and just check pass.


== Acceptance

- No reference to the four functions remains anywhere in the repo.
- The three strings exist in no locale, and the locales keep equal key sets.
- just check is green.


== Invariants

- ENGINE and step_firmware_old keep their callers.
- No behavior changes; this is dead-code removal only.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml


== Risks

- Removing step_firmware_old by mistake would break four call sites; grep
  before deleting.

