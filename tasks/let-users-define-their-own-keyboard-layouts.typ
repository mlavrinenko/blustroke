#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Let users define their own keyboard layouts",
  priority: 5,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    14,
  )[User tables with a tolerant store, a drawn-keyboard editor and an in-use delete guard; JVM green, host check waits on the maintainer.],
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
  )[generated built-ins and user tables meet in LayoutCatalog]
    + depends-on("generate-keyboard-layout-data-from-xkb.typ"),
)

== AS-IS

Built-in layouts only: `LayoutCatalog` offers US and Russian, a profile picks
one by id, and there is no way to add another without rebuilding the app. The
Kotlin `Layout` trait is a hand-written object per table, so a new layout is a
new source file.


== TO-BE

Settings gains a Keyboard layouts section: add, edit, duplicate and delete a
layout. A user layout is a named table of character to key strokes (physical
scancode plus modifiers) stored like profiles are, resolved by id by
`LayoutCatalog` and selected by a profile exactly like a built-in. The shipped
tables stay read-only defaults to copy from, and a profile keeps working when
the layout it names is gone.


== Plan

+ Model one stored layout (id, name, default modifiers, entries) with a
+ tolerant encode/decode pair next to `ProfileBook`, and pin it in JVM tests.
+ Implement `StoredLayout : Layout` over that table; make `LayoutCatalog`
+ merge stored and built-in entries, built-ins read-only.
+ Add Settings -> Keyboard layouts: list, add from scratch or copy a built-in,
+ edit a table, delete with a refusal while a profile still names it.
+ Design the entry editor around tapping a drawn keyboard for the physical
+ key, then entering the character, so no scancode is typed by hand.
+ Verify one user layout on a real host, then record the limits.


== Acceptance

+ A layout created in the app types a sample correctly on its host, with no
+ rebuild.
+ It survives a restart and a profile can select it immediately.
+ Deleting a layout a profile names is refused or repoints the profile, never
+ leaves one broken.
+ Built-in tables stay shipped and read-only, and the golden corpus stays
+ shared.


== Non-goals

- Importing xkb files or syncing layouts between devices.
- Dead-key composition beyond what the table can express as strokes.


== Files

- android/app/src/main/java/com/blustroke/app/StoredLayout.kt
- android/app/src/main/java/com/blustroke/app/LayoutPrefs.kt
- android/app/src/main/java/com/blustroke/app/LayoutController.kt
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/KeyboardLayoutsSection.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/DrawnKey.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/ProfilesSection.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/SettingsNav.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/SettingsScreen.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/test/java/com/blustroke/app/KeyboardLayoutTest.kt
- android/app/src/test/java/com/blustroke/app/ui/settings/SettingsNavTest.kt
- android/README.md
- ROADMAP.md


== Risks

- A layout must match what the host actually types; verify on a real host, the
- JVM tests only pin the table.
- One key can carry several characters (shift levels); keep the model able to
- express that instead of one character per key.


== Outcome

- A `StoredLayout` is an id, a name, a default modifier level and a list of
  entries (code point to HID scancode plus held mods); it implements the
  existing `Layout` trait, so one key carries its shift and AltGr levels.
  `encodeLayouts`/`decodeLayouts` sit beside the profile codec and drop a
  malformed record or entry, fall back to the default mods and keep the rest.
- `LayoutCatalog` merges the generated built-ins with the stored tables,
  built-ins first and always winning, so a stored id cannot shadow one and a
  profile naming a missing layout still resolves to the default. A
  `LayoutController` persists the store and its delete refuses a layout a
  profile still names; `DictationController` and the service read it, and an
  edit restarts a live session so a profile picks the change up at once.
- Settings -> Keyboard layouts lists the read-only built-ins (Copy) and the
  user's layouts (Edit, Duplicate, Delete) and edits a table by tapping a
  drawn physical keyboard then entering the character, so no scancode is
  typed by hand. The profile editor offers user layouts beside the built-ins.
- The generated asset and the Kotlin `:proto` module are untouched, so the
  golden corpus and the Rust mirror stay shared.
- Verified without hardware: `just android-test` green (new
  `KeyboardLayoutTest` plus the `SettingsNavTest` order), `just lint-kotlin`
  and `just android-compile` green, and `just check` / `just fix-check` green
  with outdatty re-confirmed for the `android-build` and `proto-docs`
  dependents. Commits `d88d1b1`, `0dfaed1`, `c07da27`, and the task commit
  that follows.
- Left to the maintainer: the acceptance host check — create a layout in the
  app and type a sample through the dongle on a real PC, with no rebuild.
- Deliberate limits: an entry is one key stroke per character, so a dead-key
  sequence is not expressible (a non-goal); the drawn keyboard is the main
  alphanumeric block, not the keypad.

