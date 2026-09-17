#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rename profiles to devices and drop model refs",
  priority: 7,
  tags: ("android", "ui"),
  status: wip(2026, 9, 17)[parallel to the pending 2-pass device check],
  links: (),
)

== AS-IS

`Profile` (`android/app/src/main/java/com/blustroke/app/Profile.kt`) carries a
name, ordered host layouts, an ordered language preference list, a model pin
and a second-pass model ref; `ProfileBook`, `ProfileController`,
`ProfilePrefs` and `ui/settings/ProfilesSection.kt` implement it, and
`DictationController.activate` refuses a model whose coverage misses the
active profile's languages. Bucket fields live inside the machine record.


== TO-BE

A `Device` is one computer: id, name, ordered host layouts, switch chord,
nothing else. Both model refs leave the type; the active streaming model and
the second-pass model become global `ModelPrefs` state. The stored book keeps
loading old records (layout order and chord survive, dropped fields are
ignored), the Settings section is renamed Devices, and dictation resolves the
global model with the second pass read from its own pref.


== Plan

+ Rename the types, files, tests and storage accessors; keep the stored keys
  so an existing install migrates in place.
+ Simplify the record codec to the machine fields and drop the dead language
  parsing, keeping the exit tolerant of a legacy record.
+ Move the second-pass choice to `ModelPrefs` and thread it through
  `DictationController` and `DictationService`.
+ Update strings, `values-ru` and `values-zh-rCN` in the same commit, then
  `just check` and `just android-test`.


== Acceptance

+ A legacy 7-field record decodes to a Device with its layouts and chord and
  no model or language fields; the new encode round-trips.
+ No `Profile` identifier or `profiles_*` string remains in the app source.
+ Second pass turns on and off through `ModelPrefs` and reaches the service.
+ `just check` is green.


== Non-goals

- Deriving languages from layouts; that is the next task.


== Files

- android/app/src/main/java/com/blustroke/app/Profile.kt
- android/app/src/main/java/com/blustroke/app/ProfileController.kt
- android/app/src/main/java/com/blustroke/app/ProfilePrefs.kt
- android/app/src/main/java/com/blustroke/app/ModelPrefs.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/res/values/strings.xml, values-ru, values-zh-rCN


== Risks

- A missed Identifier leaves the app compiling against both shapes; grep for
  `rofile` and `profiles` as the last step.

