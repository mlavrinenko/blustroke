#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Put the device and models in the Dictate header",
  priority: 5,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    18,
  )[header and controls row implemented; reviewed by a sub-agent],
  links: depends-on(
    "rename-profiles-to-devices-and-drop-model-refs.typ",
  )[device and global model state],
)

== AS-IS

The shell's `BrandBar` shows only the app name. The Dictate controls row is
status chip + Listen + Clear + Copy: the chip squeezes and truncates to
"No", the Listen button resizes with its verb, and clear/copy are rarely
used icon buttons whose long-press undo is undiscoverable.


== TO-BE

The brand row says `blustroke @ <device>` with a smaller second line
`<main model> & <second pass>`; unset parts leave the line out. The controls
row is the status chip with the freed room, a fixed-width Listen button, and
an overflow menu with Copy transcript / Clear transcript / Undo last phrase.


== Plan

+ Device/model resolution into the shell header, driven by the same state
  the screens read.
+ Rework `ControlsRow`: flexible chip, fixed-width Listen, `DropdownMenu`
  for the three actions; drop the long-press-only undo.
+ Strings for the header and the menu in the three locales; update README
  and ROADMAP.


== Acceptance

+ No control in the row changes width when the Listen verb changes.
+ The menu reaches copy, clear and undo; copy and clear still work when the
  transcript is empty.
+ The header names the active device and models, and hides a line when its
  value is unset.
+ `just check` is green.


== Non-goals

- A colour picker for the device name.


== Files

- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt


== Risks

- The header must not jump in height between destinations; reserve the
  second line.

