#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Let users define their own keyboard layouts",
  priority: 5,
  tags: ("android", "ui"),
  status: proposed(2026, 9, 13),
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

- android/app/src/main/java/com/blustroke/app/
- android/proto/
- android/README.md


== Risks

- A layout must match what the host actually types; verify on a real host, the
- JVM tests only pin the table.
- One key can carry several characters (shift levels); keep the model able to
- express that instead of one character per key.

