#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Group the 2-pass models under a sub-header",
  priority: 6,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[2-PASS header above the five offline entries; mode dropped from meta and names; verified on the Honor],
)

== AS-IS

The Models screen is one flat list, and every offline row's details line
repeats its mode (`2-pass`); the five offline display names also start with
`2-pass `, so the phrase appears once per row on top of the switch.


== TO-BE

`controller.catalog` is split by `mode`: the streaming entries stay in
catalog order, then an uppercase `2-pass` sub-header introduces the offline
group. The meta line drops the mode (size, RTF and RAM only) and the five
offline display names drop the `2-pass ` prefix, since the header carries
it. The brand bar still marks a second pass with its x2 badge.


== Plan

+ Split the list into two groups in ModelsScreen with a section header.
+ Replace `models_meta` with a mode-free string; drop the name prefixes in
  model-catalog.txt.
+ Update the ModelsStateTest mode-name pin and the android/README.md
  Models-screen paragraph; run `just check` and `just outdatty-update`.


== Acceptance

+ The Models screen draws the streaming list, then a `2-pass` sub-header
  above all five offline entries, in catalog order.
+ No row's name or meta line repeats the mode.
+ `just check` is green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/models/ModelsScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/models/ModelRow.kt
- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/res/values/strings.xml


== Risks

- none
