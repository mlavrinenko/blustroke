#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Drop the second-pass on/off line from a model row",
  priority: 7,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[summary carries coverage and warnings only; state strings deleted; verified on the Honor],
  links: depends-on(
    "lead-every-model-row-with-a-radio.typ",
  )[the radio is what replaces the on/off text],
)

== AS-IS

A row whose 2-pass entry is picked appends "second pass on" to its summary,
and every other offline row appends "second pass off", duplicating what the
radio already shows.


== TO-BE

The summary carries coverage, the in-use device and the missing-language
warning only; the two state strings are deleted.


== Plan

+ Remove the passState span from ModelRow's summary.
+ Delete models_second_pass_state_on/off and the unused parameter.
+ Run `just check`.


== Acceptance

+ No row summary contains "second pass".
+ `just check` is green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/models/ModelRow.kt
- android/app/src/main/res/values/strings.xml


== Risks

- none
