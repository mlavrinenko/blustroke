#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Lead every model row with a radio",
  priority: 6,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    19,
  )[leading radios replace the Activate button and the unfolded switch; blocked taps still explain; verified on the Honor],
)

== AS-IS

A streaming row offers a trailing Activate button. A 2-pass entry can only
be turned on by expanding the row and finding the second-pass switch, so
enabling costs two taps, and the button crowds the name it sits next to.


== TO-BE

Every row starts with a radio button. In the streaming group the radio is
the active model: one is always checked, a tap on another row runs the
existing device-activation flow, and the checked one is inert. In the
2-pass group the radio is the second pass: tapping an installed entry turns
it on from the collapsed row, tapping the checked one turns it off, and the
existing refusals (not installed, missing coverage) still open the reason
dialog. A not-ready row shows a disabled radio. The trailing control is
only Download/Retry.


== Plan

+ Add `selectable` (a verified install) to ModelRowUi and retire the
  ACTIVATE action; pin both in ModelsStateTest first.
+ Render the leading RadioButton in ModelRow, wired to onSelect, with the
  blocked case announcing its problem; drop the trailing Activate button.
+ Wire the callbacks in ModelsScreen: streaming selection to the device
  flow, 2-pass selection to chooseSecondPass (null when unchecked).
+ Run `just check`.


== Acceptance

+ Turning a 2-pass model on takes one tap on its collapsed row; tapping it
  again turns the pass off.
+ Exactly one radio is checked per group; the streaming group always has
  one checked.
+ A blocked 2-pass radio still announces why on a tap.
+ `just check` is green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/models/ModelRow.kt
- android/app/src/main/java/com/blustroke/app/ui/models/ModelsScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/models/ModelsState.kt
- android/app/src/test/java/com/blustroke/app/ui/models/ModelsStateTest.kt


== Risks

- none
