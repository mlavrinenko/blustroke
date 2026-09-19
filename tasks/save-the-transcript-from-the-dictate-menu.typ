#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Save the transcript from the Dictate menu",
  priority: 5,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[Save under Copy through the system picker, minute-stamped UTF-8 write, strings in three locales, README updated; android-test, lint, compile and just check green.],
)

== AS-IS

The Dictate overflow menu carries **Copy transcript**, **Clear transcript** and
**Delete last phrase**; Copy is the only way text leaves the app, and a
clipboard is one paste away from being lost. There is no file the user can
keep, and on scoped storage (minSdk 29) the app cannot write a shared
location without the user choosing one.


== TO-BE

A **Save transcript** item sits directly under **Copy transcript**, disabled
on an empty transcript like Copy. It opens the system document picker
(`ActivityResultContracts.CreateDocument("text/plain")`) with a minute-stamped
suggested name (`blustroke-transcript-YYYYMMDD-HHmm.txt`) and writes the
transcript to the returned URI as UTF-8, with no storage permission on any
supported API. The write is logged and toasted either way, since the picker's
own UI says nothing about it.


== Plan

+ Pure `transcriptFileName` in `DictateState.kt`, JVM-tested for the minute
  stamp.
+ The launcher, the menu item under Copy and the `saveTranscript` write in
  `DictateScreen.kt`.
+ Strings in the three locales; the README menu mentions updated.
+ `just android-check`, `just android-test`, `just check`.


== Acceptance

+ Save is disabled while the transcript is empty.
+ Saving writes exactly the transcript shown, as UTF-8, to the document the
  user picked; success and failure each toast and log.
+ No storage permission appears in the manifest or in a runtime prompt.
+ `just android-test`, `just lint-kotlin` and `just android-compile` pass.


== Non-goals

- Auto-saving to a fixed location, a share sheet, per-segment exports.


== Files

- `android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt`
- `android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt`
- `android/app/src/main/res/values/strings.xml` (plus `values-ru`, `values-zh-rCN`)
- `android/README.md`


== Risks

- none

