#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Generate keyboard layout data from xkb",
  priority: 6,
  tags: ("android", "proto"),
  status: done(2026, 9, 14),
  links: depends-on("add-a-pinned-vm-for-host-layout-tests.typ"),
)

== AS-IS

Layout tables are hand-written: US lives twice (Rust `proto/src/layout.rs`
and the Kotlin `Layout.kt`), and Russian was derived once with `xkbcli` but
the derivation is not committed. Each new layout is hours of manual work and
the two mirrors can drift; only two layouts exist, and the Russian table was
derived by mapping XKB key names to QWERTY positions by hand.

This task also carries the scope of the retired
`support-non-us-keyboard-layouts`: the remaining de/fr/es tables, the per-OS
quirks, and host verification, so `Layout` support ends as generated data
rather than a growing set of hand objects.

== TO-BE

xkeyboard-config, read through libxkbcommon, is the source of truth. A
committed generator walks a tracked list of layouts and variants and writes
their reverse maps (code point, physical position, modifiers) into an app
asset, which `LayoutCatalog` loads the way the catalog loads
`languages.txt`; the picker then offers every layout in the list, and adding
one is a data change plus `just layouts`.

Adding a language or a layout is configuration, not code: no new Kotlin or
Rust source file per table, and no hand-written Russian next to a generated
one. The first generated set beyond US and Russian is de, fr and es, whose
level-3 characters are reachable because the wire now carries every modifier
bit (`send-every-hid-modifier-bit`, `RALT`/AltGr included). The per-OS
differences (AltGr on Windows and Linux, Option on macOS, dead keys) and the
characters that stay unsupported are recorded, and a character no table can
express is reported, never mistyped.

== Plan

+ Pin the generator: nixpkgs libxkbcommon and a small helper (or `xkbcli
+ compile-keymap` plus `how-to-type --keysym`) behind `just layouts`.
+ Convert XKB key codes to HID usages through a committed position table:
+ XKB names (AD01, AC11, LSGT, ...) are physical positions, and the
+ keycode-minus-eight arithmetic is wrong for the alphanumeric block, so
+ every position is spelled out once and checked against the US table.
+ Write the asset, parse it in `LayoutCatalog`, and pick layouts from it.
+ Test: the generated Russian table equals the current hand table except for
+ characters it deliberately refuses; one DE sentence types on a Linux host.
+ Roll the existing Russian table into the generated set and retire the hand
+ table, keeping the golden vectors.
+ Add de/fr/es with their AltGr levels; document the Windows and macOS
+ variants and the characters that remain refused.
+ Verify against `scripts/layout-chords.tsv` with nixpkgs `xkbcli`, never
+ against the developer's own session.

== Acceptance

+ `just layouts` regenerates the asset deterministically from the pinned
+ libxkbcommon build, with no network and no runtime dependency.
+ The app parses the asset and offers a layout per listed entry.
+ A new layout is added by editing the tracked layout list and running
+ `just layouts`, with no Kotlin or Rust table written by hand.
+ The generated Russian table matches `Russian.kt` row for row, or every
+ difference is explained in the task outcome.
+ At least one AltGr layout (de) satisfies its rows in the corpus.

== Non-goals

- Writing new layout tables by hand for any language.
- IMEs, CJK input, or dead-key composition beyond what a table can express.

== Files

- scripts/ (the generator, the layout list and layout-chords.tsv)
- Justfile
- android/app/src/main/assets/layouts.txt (generated)
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt
- android/proto/src/main/kotlin/com/blustroke/proto/
- android/README.md
- ROADMAP.md

== Risks

- The position table is the one hand-made artifact left; it is small, but a
- wrong row mistypes silently on the host, so the US-table cross-check and a
- host sentence stay in the acceptance.
- Dead keys and AltGr differ between Windows, macOS and Linux; the generator
- emits one mapping and the docs record where a host diverges.

== Outcome (2026, 9, 14)

`just layouts` compiles `scripts/layouts.tsv` through nixpkgs libxkbcommon
(`xkbcli compile-keymap` for the symbols, `how-to-type --keymap` per keysym)
and writes `android/app/src/main/assets/layouts.txt`: us 99, ru 101, de 175,
fr 166, es 162 code points, each a HID scancode and modifier byte. Every run
checks the result against `scripts/layout-chords.tsv` and refuses to write an
asset a corpus row contradicts. `just check`'s `layouts-check` arm regenerates
and fails on drift, so a hand edit cannot pass.

`scripts/layout-positions.tsv` is the one hand-made table, authored from the
kernel's HID-usage-to-keycode table and xkb's evdev keycodes, and checked by
the corpus. libxkbcommon's keysym-to-Unicode table is read through ctypes,
because an xkb keysym is not a code point (`Cyrillic_er` is 0x06d2 but composes
U+0440); keypad keysyms are skipped so `KP_Add` cannot shadow the equals key.

`LayoutCatalog` is a class that parses the asset (`parse`/`load`/`EMPTY`), and
`DictationController` loads it beside `languages.txt`; the profile picker,
Settings and the typing plan all resolve through it. The Kotlin `Russian.kt`
hand table is deleted: the generated ru table matches it row for row, with
three extras (BackSpace, `¦` on Shift+LSGT, `₽` on AltGr+8). The Kotlin
`UsEnglish` table stays, because it is the golden-vector mirror of the Rust
table in `android/proto`; `FrameTransportTest`'s non-US fixture replaces the
deleted `Russian`.

`LinkSession` no longer compares `layout === UsEnglish`: a `dongleKnowsLayout`
flag (default `layout === UsEnglish`) says whether the firmware's own table
covers the layout, so the app passes the generated `us` and still takes the
snapshot path. Docs updated: `android/README.md`, `ROADMAP.md` and the
`## Layout data` section of `docs/development.md`.

Acceptance: `just layouts` and `layouts-check` green; `android-check` and
`android-test` green; Russian row-for-row above; de's AltGr rows pass the
corpus. Commits: `47abeab`, `9c981dc`, and the loader commit that follows.

Follow-up (same day). Two decisions overturned parts of this: the Kotlin
`UsEnglish` table did not stay. The generator now reads libxkbcommon in
process instead of shelling out `xkbcli` per keysym (the asset is
byte-identical, the run drops from ~22s to ~0.1s), and `android/proto`
bundles `layouts.txt` as a classpath resource so `UsEnglish` and
`LayoutCatalog` read the generated `us` table. The hand Kotlin table is gone;
the golden vectors now pin the generated data against the Rust table. The
per-OS divergences this task left implicit are filed as
`support-windows-altgr-host-layouts` and `support-macos-option-host-layouts`.
