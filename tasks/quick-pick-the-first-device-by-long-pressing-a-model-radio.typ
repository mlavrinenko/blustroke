#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Quick-pick the first device by long-pressing a model radio",
  priority: 5,
  tags: ("android",),
  status: done(2026, 9, 20),
)

== AS-IS

Tapping a model radio on the Models screen opens `DevicePickerSheet`:
`deviceMatches` lists full fits first, a full-fit row activates on tap, a
dimmed row opens the “Use anyway?” `AlertDialog`, and a New device row opens
the editor. There is no shortcut, so the common case — the first, best-fit
device — costs a tap, a sheet animation and a second tap. The warn dialog
lives inline in `DevicePickerSheet`, unreachable from anywhere else.


== TO-BE

A long-press on a streaming model’s radio activates the model on the first
row of that picker list without opening the sheet: `deviceMatches(…).first()`,
i.e. a full fit when the device book has one. A non-FULL first match still
asks first, through the same “Use anyway? [Cancel] [Use anyway]” text, now a
shared `UseAnywayDialog` the sheet also uses. A long-press on a 2-pass radio
or a disabled radio does nothing; with no devices at all it falls back to the
tap flow (auto-created matching device or the editor). The gesture carries a
long-click label so TalkBack can announce it.


== Plan

+ Extract the warn dialog from `DevicePickerSheet` into `UseAnywayDialog`,
  call it from the sheet and from the new quick-pick path.
+ Add `firstDeviceMatch` beside `deviceMatches` in Device.kt —
  `deviceMatches(…).firstOrNull()` — with a JVM test pinning that a full fit
  beats an earlier partial row and that an empty book yields null.
+ Give `SelectionRadio` an `onLongSelect` via `combinedClickable(role =
  Role.RadioButton)`, gated to streaming rows so the 2-pass radio is
  unchanged.
+ Wire the Models screen: FULL activates on the spot, non-FULL opens the
  dialog, no match falls back to the tap handler; keep the sheet’s own path
  intact.
+ Add the `models_quick_pick` long-click label to the default, ru and zh-rCN
  locales, then run `just fix-check` and `just check`.


== Acceptance

- Long-pressing a streaming model’s radio with at least one device never
  opens the picker sheet and activates on the first picker row.
- When that first row misses languages, the “Use anyway?” dialog appears;
  Cancel leaves the active model and device unchanged, Use anyway activates.
- A long-press on a 2-pass radio, on a disabled radio or with an empty device
  book changes nothing that a tap would not do.
- `firstDeviceMatch` is pinned by a JVM test and `just check` is green.


== Non-goals

- No visible hint or onboarding text for the gesture.
- No change to the picker sheet’s own rows or to any device-row gesture.


== Files

- android/app/src/main/java/com/blustroke/app/ui/models/ModelsScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/models/ModelRow.kt
- android/app/src/main/java/com/blustroke/app/ui/models/DevicePicker.kt
- android/app/src/main/java/com/blustroke/app/Device.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/test/java/com/blustroke/app/DeviceMatchTest.kt


== Risks

- A long-press on a selectable radio can fight TalkBack’s own long-press, but
  `combinedClickable` is the single standard detector and the child radio’s
  role/selected semantics stay merged into the clickable node.

