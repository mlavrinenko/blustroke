#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild the Devices screen compactly",
  priority: 6,
  tags: ("android", "ui"),
  status: done(2026, 9, 18)[landed in 510d940],
  links: depends-on(
    "rename-profiles-to-devices-and-drop-model-refs.typ",
  )[the Device type]
    + depends-on(
      "derive-device-languages-from-host-layouts.typ",
    )[the derived language summary],
)

== AS-IS

`ui/settings/ProfilesSection.kt` is a wall of guidance prose around an
inline editor that also asks for languages, a model pin and a second pass.
The row shows a summary line and four text buttons.


== TO-BE

Settings -> Devices lists one compact row per computer (name, layouts, the
derived languages), every explanatory paragraph behind a clickable info
icon, and the editor is a full-height sheet holding only name, layouts and
the switch hotkey. The same editor is callable with a prefill seed, so the
Models flow can open it; saving from there is the caller's callback.


== Plan

+ Extract `DeviceEditor` from the section and wrap it in a modal sheet with
  a reusable `InfoIcon` dialog; move each guidance string into it.
+ Dense rows: name and summary, Use/Active, edit, and an overflow with copy
  and delete; keep the 48 dp targets.
+ Rewrite the device strings for the three locales and delete the orphaned
  ones.


== Acceptance

+ No guidance paragraph is visible by default on the Devices screen or in
  the editor; each is reachable from an (i).
+ The editor has no language, model or second-pass controls.
+ The sheet opens from a caller-provided draft and reports save/cancel.
+ `just check` is green.


== Non-goals

- Wiring the sheet into the Models activation flow (next task).


== Files

- android/app/src/main/java/com/blustroke/app/ui/settings/ProfilesSection.kt
- android/app/src/main/res/values/strings.xml


== Risks

- Deleting a string the paraphrase test still references; run
  `just android-test` before calling the rename done.


== Outcome

- Commit 510d940.
- `DevicesSection` is a compact list: a row taps to edit, the trailing control
  activates (a check badge when active), and copy/delete sit in an overflow.
  The summary is the layout cycle plus the languages derived from it.
- `ui/Components.kt` gained `InfoHint`, the (i)-opens-a-dialog control; the
  section's guidance and the editor's layout/chord notes live there, and only
  the multi-layout hotkey validation stays visible.
- `ui/devices/DeviceEditor.kt` is the standalone `DeviceEditorSheet` (name,
  ordered layouts, switch hotkey, prefill seed) the Models activation flow
  opens next.
- Strings for all three locales; `just check` and `just android-test` green.
