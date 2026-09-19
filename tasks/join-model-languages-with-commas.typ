#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Join model languages with commas",
  priority: 8,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[LanguageCatalog labels join with a comma; DeviceMatch seed pin updated],
)

== AS-IS

LanguageCatalog.label joins a coverage or preference list with " + ", so a
bilingual model reads "Chinese + English".


== TO-BE

Both label overloads join with ", " everywhere they render: the Models
rows, the coverage notes, the device pickers and the device summaries.


== Plan

+ Change the separator in LanguageCatalog.label.
+ Update the LanguageCatalogTest pin.
+ Run `just check`.


== Acceptance

+ A bilingual model reads "Chinese, English" on the Models screen.
+ No language label anywhere joins with " + ".
+ `just check` is green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/Languages.kt
- android/app/src/test/java/com/blustroke/app/LanguageCatalogTest.kt


== Risks

- none
