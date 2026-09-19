#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support macOS Option host layouts",
  priority: 4,
  tags: ("android",),
  status: blocked(
    2026,
    9,
    19,
  )[needs a real macOS host: a Mac or the GitHub runner, and the runner needs these commits pushed],
  links: depends-on(
    "carry-the-host-os-on-each-device.typ",
  )[the plan resolves a device's OS to the macOS table]
    + related(
      "generate-keyboard-layout-data-from-xkb.typ",
      "resolve-per-os-layout-maps-by-device-os.typ",
      "support-windows-altgr-host-layouts.typ",
    )[surfaced by the xkb generator; the resource this capture fills; the same harness, the other host],
)

== AS-IS

`LayoutCatalog` resolves a device's layout through `layouts-<os>.txt` when
the build ships one, and no map has been captured: a macOS device still
types the Linux table. The divergence is real — Option is its own modifier,
German `@` is Option+L rather than AltGr+Q, and the composed character
depends on the input source — and nothing in the tree produces the map.

== TO-BE

The macOS map exists, captured from Apple's own tables. A
`workflow_dispatch` job on the repo's `macos-latest` runner (or
`just host-layouts-macos` on any Mac) walks every position and modifier
level through `TISSelectInputSource` plus `UCKeyTranslate` for the layouts
`scripts/layouts.tsv` lists, selects each input source by id, treats a dead
key as no character, and writes
`android/proto/src/main/resources/layouts-macos.txt` in the asset's block
format with the macOS build and the input-source ids in its header. The run
is committed; a Mac device types through it, and a character no macOS chord
produces is reported, never mistyped.

== Plan

+ Write the harness (Swift) and a `just host-layouts-macos` recipe: walk
  every macOS virtual keycode and shift level with `UCKeyTranslate`, and
  label each keycode with its HID usage through the asset's `us` section, so
  US positions do not need a new hand table. A keycode the US section cannot
  label is reported, not guessed.
+ Make the harness fail on pinned samples (German `@` is Option+L) so a
  wrong input source fails the run instead of committing a wrong map, and
  have it write `layouts-macos.txt` with the macOS build and input-source
  ids in its header.
+ Add the `workflow_dispatch` job on `macos-latest` that runs the same recipe
  and uploads the written asset.
+ Run it on a Mac (or the runner, once pushed), commit the map, and verify
  the plan types a de/fr/es sample through it.

== Acceptance

+ `layouts-macos.txt` is generated on macOS from Apple's tables and committed
  with the macOS build and input-source ids in its header; re-running the
  recipe reproduces it.
+ A macOS device's plan types through the map; a character it lacks is
  reported as unsupported.
+ `just check` stays green on Linux with the map committed.

== Non-goals

- Windows AltGr (tracked separately).
- Composing through macOS dead keys beyond what a table can express.
- Detecting the host OS over USB; the device carries it.
- Committing an empty placeholder: absent is the state until the harness
  runs.

== Files

- .github/workflows/host-layouts.yml
- Justfile
- scripts/layout-harness-macos.swift
- android/proto/src/main/resources/layouts-macos.txt (generated)
- docs/development.md

== Risks

- macOS ships several input sources per language and their Option maps
  differ; the harness pins the id and fails on its sample, so a wrong pick
  never lands.
- A runner image's macOS build moves; the header names the build and the
  recipe re-run is how it refreshes.
- A keycode the US section cannot label stays out of the map and is reported
  as unsupported rather than guessed.
