#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support non-US keyboard layouts",
  priority: 6,
  tags: ("proto", "android"),
  status: proposed(2026, 9, 13),
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1]
    + depends-on("add-profiles-per-remote-machine.typ"),
)

== AS-IS

- The `Layout` trait has one implementation, US English. On a German or French
  host the scancodes produce the wrong characters, and there is no place to say
  which layout the host uses.

== TO-BE

- Layout tables beyond US English, selected by the active profile. The
  scancode limits are documented: characters a layout cannot express through
  scancodes use the OS path (Windows Alt codes, macOS Option sequences, Linux
  compose) only where it is dependable, and otherwise fail loudly.

== Plan

+ Add the layout tables the maintainer actually needs first, each verified on
+ its host OS, behind the existing trait and the shared golden vectors.
+ Route the active profile's layout into the diff and the app's own preview.
+ Record per-OS quirks and the characters that remain unsupported.

== Progress

- 2026-09-13: Russian (ЙЦУКЕН) landed app-side — a `Russian` table in the
  Kotlin proto mirror, selected by the active profile, planned on the phone as
  one `0x05` key press per stroke. US keeps the dongle-side snapshot diff, so
  no protocol change was needed. Typing on a real host is still to verify.
- Open: de/fr/es need right-Alt/AltGr; the wire now carries every modifier
  bit (`send-every-hid-modifier-bit`), so only the tables themselves are
  missing. A user-defined layout editor is filed as its own task.

== Acceptance

+ At least one non-US layout types a sample correctly on its target OS.
+ An unsupported character is reported, never silently mistyped.
+ Tests pin the new tables and the golden corpus stays shared.

== Non-goals

- Every layout at once.
- IMEs, CJK input, or dead-key composition beyond the documented paths.

== Files

- proto/src/layout.rs
- proto/testdata/vectors.txt
- android/proto/
- android/README.md
- ROADMAP.md

== Risks

- Virtual-key/scan-code mismatches across OSes; verify on the real host.
- Dead keys and AltGr differ between Windows, macOS and Linux; do not assume
  one strategy fits all.
