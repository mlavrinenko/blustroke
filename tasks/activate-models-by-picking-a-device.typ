#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Activate models by picking a device",
  priority: 6,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    18,
  )[activation flow, dense rows and second-pass switch implemented; reviewed by a sub-agent over three rounds],
  links: depends-on(
    "rebuild-the-devices-screen-compactly.typ",
  )[reuses the editor sheet],
)

== AS-IS

The Models screen draws a tall card per entry and its Activate either sets
the global model or pins the active profile, refusing when the profile's
languages are not covered. A second pass is a profile field, invisible from
here.


== TO-BE

Models are dense one-line rows that expand on tap for size, mode, RTF, RAM,
delete and the second-pass switch. Activate opens a device sheet: devices
the model covers fully first, the rest dimmed with the languages they miss,
and a New device row. With no devices a single-language model creates the
matching device and activates; a multilingual model opens the device editor
prefilled with a layout per language that has one, and saving creates and
activates. The active row reads "in use on <device>".


== Plan

+ Pure `deviceMatches(entry, devices, layouts)` and `secondPassEligible`
  functions with JVM tests for ordering, missing languages and eligibility.
+ Rebuild the row and the details expansion; add the sheet and the
  auto-create/prefill decisions.
+ Second-pass switch per offline entry, disabled with a dialog reason, one
  at a time through `ModelPrefs`.


== Acceptance

+ Activating the English model on a fresh install creates a US device,
  activates both, and logs it.
+ Activating the zh-en model opens the editor prefilled with US; save
  creates and activates, cancel changes nothing.
+ An incompatible second pass cannot be switched on and a tap says why in
  the active model's terms.
+ `just check` is green.


== Non-goals

- Transliteration, or typing a language no layout can type.


== Files

- android/app/src/main/java/com/blustroke/app/ui/models/ModelsScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/models/ModelsState.kt


== Risks

- Auto-creation must never overwrite a user's device; it only fires with an
  empty list.

