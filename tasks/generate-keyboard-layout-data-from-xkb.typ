#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Generate keyboard layout data from xkb",
  priority: 6,
  tags: ("android", "proto"),
  status: proposed(2026, 9, 13),
)

== AS-IS

Layout tables are hand-written: US lives twice (Rust `proto/src/layout.rs`
and the Kotlin `Layout.kt`), and Russian was derived once with `xkbcli` but
the derivation is not committed. Each new layout is hours of manual work and
the two mirrors can drift; only two layouts exist, and the Russian table was
derived by mapping XKB key names to QWERTY positions by hand.


== TO-BE

xkeyboard-config, read through libxkbcommon, is the source of truth. A
committed generator walks a tracked list of layouts and variants and writes
their reverse maps (code point, physical position, modifiers) into an app
asset, which `LayoutCatalog` loads the way the catalog loads
`languages.txt`; the picker then offers every layout in the list, and adding
one is a data change plus `just layouts`.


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


== Acceptance

+ `just layouts` regenerates the asset deterministically from the pinned
+ libxkbcommon build, with no network and no runtime dependency.
+ The app parses the asset and offers a layout per listed entry.
+ The generated Russian table matches `Russian.kt` row for row, or every
+ difference is explained in the task outcome.


== Non-goals

- none

== Files

- scripts/ (the generator and the layout list)
- Justfile
- android/app/src/main/assets/layouts.txt (generated)
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt
- android/proto/src/main/kotlin/com/blustroke/proto/
- android/README.md


== Risks

- The position table is the one hand-made artifact left; it is small, but a
- wrong row mistypes silently on the host, so the US-table cross-check and a
- host sentence stay in the acceptance.
- AltGr levels cannot be typed until `Mods` carries right Alt; characters
- above level 2 are generated but stay refused at send time.

