#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Switch host layouts between words",
  priority: 7,
  tags: ("android", "proto"),
  status: proposed(2026, 9, 13),
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
  )[both touch the layout data a profile picks from]
    + depends-on("send-every-hid-modifier-bit.typ")
    + depends-on(
      "generate-keyboard-layout-data-from-xkb.typ",
      "add-a-pinned-vm-for-host-layout-tests.typ",
    ),
)

== AS-IS

A profile picks one host layout and a whole segment is planned in that one
table, so text that needs another layout's characters (a Latin name inside a
Russian utterance) is reported and skipped per character. The planner also
has no idea which layout the host is currently in, so it cannot use the
OS layout-switch hotkey even though the protocol has a SwitchLayout stroke.


== TO-BE

A profile lists the host layouts in the order the host cycles them, plus the
hotkey that cycles them, which the user configures per profile (Alt+Shift,
Ctrl+Shift, Super+Space, or any chord the key registry can express). The
planner splits the target text into runs, picks for each run the layout
already active when it can type it and otherwise the first listed layout that
can, and presses the switch hotkey the minimal number of times to move along
the cycle, so a mixed-script segment types as runs with switches between
them. The session tracks the host's layout across segments, and the settings
editor states that the order must match the host.


== Plan

+ Generalize the profile's single layout id into an ordered list plus a
+ switch chord (migration: one id becomes a list of one).
+ Add a run planner beside `plan()`: (text, layouts, current index, chord)
+ returns strokes including `Stroke.SwitchLayout`, and reports a run that no
+ listed layout can type.
+ Let LinkSession dispatch both paths in one session: a run the host's
+ current layout can type keeps the dongle-side snapshot when that layout is
+ US, and everything else is planned and sent as key presses, so the US
+ self-heal is not lost.
+ Settings: ordered chips with reorder plus the switch chord the user picks,
+ explain the order requirement where the profile is edited.
+ Tests: JVM cases for Cyrillic plus Latin, for a character only the second
+ layout has, and for an untypeable run; then a host check with two layouts.


== Acceptance

+ A profile with [ru, us] types "привет Blustroke" on the host with the
+ scripts intact and one switch between the runs.
+ The layout tracker survives across segments; the host is left in the
+ layout the profile says it is.
+ The switch chord is whatever the profile configures, not a constant.
+ A character no listed layout can type is reported, never silently dropped
+ or mistyped.
+ `just android-test` is green and the Rust and Kotlin codecs still agree.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/Profile.kt
- android/app/src/main/java/com/blustroke/app/FrameTransport.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/ProfilesSection.kt
- android/proto/src/main/kotlin/com/blustroke/proto/Diff.kt
- android/README.md
- ROADMAP.md


== Risks

- The switch chord is host-specific and user-configured; Super+Space needs
  the full modifier byte first, so this task depends on
  send-every-hid-modifier-bit.
- Order and current layout are user statements, not facts; a manual change on
  the PC desynchronizes the tracker until the next pick.
- Mixing the snapshot path with per-stroke runs needs care so the US
  heal-after-drop property is not lost.

