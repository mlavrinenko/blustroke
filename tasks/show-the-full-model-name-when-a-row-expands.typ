#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Show the full model name when a row expands",
  priority: 8,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[expanded details open with the full name; verified on the Honor],
)

== AS-IS

The collapsed title ellipsizes at one line, and the expanded details start
at the size/mode line, so a long model name is never readable anywhere.


== TO-BE

The expanded details open with the full name, wrapping to as many lines as
it needs, followed by the measurements, the coverage note, the transfer
state, the error and Delete.


== Plan

+ Add the name as the first text of the expanded column.
+ Run `just check`.


== Acceptance

+ Expanding "Streaming Chinese-English bilingual zipformer int8" shows the
  whole name.
+ `just check` is green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/models/ModelRow.kt


== Risks

- none
