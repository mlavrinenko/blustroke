#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Name the streaming models by architecture and precision",
  priority: 8,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[the four streaming names are architecture and precision only; just check and android-test green],
)

== AS-IS

Every streaming entry's `name` repeats what its row already shows:
`Streaming` duplicates the live group, `English`/`Russian`/`Chinese-English`
duplicate the second line's coverage, and because the field is free text the
prefix had drifted, so `English zipformer fp32 encoder` alone lacked it.


== TO-BE

The streaming names are architecture and precision only: `Zipformer int8`,
`Zipformer fp32`, `T-one`, `Bilingual zipformer int8`. The catalog header
states the rule under `name`, and the 2-pass entries keep their names.


== Plan

+ Rewrite the four streaming `name` lines in the catalog.
+ State the rule under the `name` key in the catalog header.
+ Update the two tests that used the old names as fixtures.
+ Run `just android-test` and `just check`.


== Acceptance

+ The picker and brand bar read the new names; none repeats its language
line or the streaming mode.
+ `just android-test` and `just check` are green.


== Non-goals

- Renaming the 2-pass entries.


== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/test/java/com/blustroke/app/ui/BrandBarStateTest.kt
- android/app/src/test/java/com/blustroke/app/ui/models/ModelsStateTest.kt


== Risks

- none
