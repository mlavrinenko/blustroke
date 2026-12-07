#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Switch host layouts between words",
  priority: 7,
  tags: ("android", "proto"),
  status: done(
    2026,
    9,
    14,
  )[Profile layout cycle plus a run planner and switch chord; JVM green, host check waits on the maintainer.],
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
- android/app/src/main/java/com/blustroke/app/ProfileController.kt
- android/app/src/main/java/com/blustroke/app/FrameTransport.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/ProfilesSection.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/SettingsScreen.kt
- android/proto/src/main/kotlin/com/blustroke/proto/Diff.kt
- android/proto/src/test/kotlin/com/blustroke/proto/DiffTest.kt
- android/app/src/test/java/com/blustroke/app/FrameTransportTest.kt
- android/app/src/test/java/com/blustroke/app/ProfileBookTest.kt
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

== Outcome

- A profile lists its host layouts in host-cycle order plus the switch chord
  (`Profile.layoutIds` and `Profile.switchChord`); a five-field store migrates
  to a one-layout list with no chord, and `layoutSignature` makes a reorder or
  a new chord restart the live session.
- `planRuns` in `Diff.kt` (with `SwitchChord` and `RunPlan`) splits a segment
  into runs, prefers the host's active layout, presses the chord the fewest
  forward steps to the next, reports a character no listed layout can type,
  and returns the layout index the host was left in.
- `LinkSession` tracks that index across segments and dispatches both paths in
  one session: a segment the dongle's US table can type while the tracker says
  the host is in US keeps the `Frame.Text` snapshot and its heal-after-drop;
  everything else is planned and sent as `0x05` key presses with `SwitchLayout`
  between runs. `commit` always resets the dongle shadow so a later snapshot
  types from scratch, and `invalidate` forgets a snapshot but keeps a plan's
  shadow.
- Settings edits the ordered layout list (add, remove, reorder) and the switch
  hotkey as a key plus any HID modifier bit, and warns that the order must
  match the host's cycle. The default US profile and the wire format are
  unchanged.
- Verified without hardware: `just android-test` green (new `DiffTest` plus
  the `FrameTransportTest` mixed-segment, tracker, configured-chord and US-heal
  cases and the `ProfileBookTest` migration/signature cases); `just test`,
  `just check` and `just fix-check` green, so the Rust and Kotlin codecs still
  agree on the untouched vectors. Commits `67f1f1b`, `15b7f4a`, `633ab62`, and
  the task commit that follows.
- Left to the maintainer: the host check with two layouts — typing
  "привет Blustroke" through the dongle on a real PC with the scripts intact
  and one switch (plus the on-Honor check).
- Follow-up: the modifier-only limit is gone. A chord frame may carry the boot
  report's zero scancode, so Alt+Shift is expressible; the firmware stages the
  modifier bits so the host sees the second one go down, and the device editor
  offers the common keys as chips with a hex field for the rest.

