#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support macOS Option host layouts",
  priority: 4,
  tags: ("android",),
  status: proposed(2026, 9, 14),
  links: depends-on(
    "carry-the-host-os-on-each-device.typ",
  )[the plan resolves a device's OS to the macOS table]
    + related(
      "generate-keyboard-layout-data-from-xkb.typ",
      "support-windows-altgr-host-layouts.typ",
    )[surfaced by the xkb generator; the same runner harness, the other host],
)

== AS-IS

`layouts.txt` is generated from Linux XKB data alone. On macOS the same
HID chord is read against the macOS layout: Option is its own modifier,
many Option chords are dead keys or compose different characters, and the
character depends on the input source too (German `@` is Option+L under
"Deutsch", Option+Q under "Deutsch - Standard"). The asset's de/fr/es
AltGr rows therefore describe Linux, not the Mac, and nothing in the tree
records where macOS diverges.

== TO-BE

macOS is a checked target. A `workflow_dispatch` job on the repo's
`macos-latest` runner walks every position and modifier level through the
host's own Keyboard Layout Services (`TISSelectInputSource` plus
`UCKeyTranslate`) for the listed layouts and writes `layout-map-macos.tsv`
with the macOS build and the input-source ids in its header; the file is
committed and the generator emits it as each layout's macOS section. A
device whose `HostOs` is macOS resolves through that section; a character
no macOS chord produces is absent and reported, never mistyped.

== Plan

+ Land `carry-the-host-os-on-each-device` first: the plan picks the macOS
  section by the device's OS.
+ Add the macOS virtual keycode to `scripts/layout-positions.tsv`, the
  position half the harness reads; cross-check it against the US map.
+ Write the harness and the workflow: select each input source by id, walk
  every position and shift level with `UCKeyTranslate`, treat a dead key as
  no character, and write `scripts/layout-map-macos.tsv` plus sample rows
  next to `scripts/layout-chords.tsv`.
+ Run the job, commit its output, and teach `generate-layouts.py` to emit
  the macOS sections and `LayoutCatalog` to resolve them by `Device.os`
  while the picker keeps showing the base layout.
+ Report a character the macOS section lacks as unsupported in the typing
  plan instead of falling back to the Linux chord.

== Acceptance

+ `layout-map-macos.tsv` is generated on the runner from Apple's own tables
  and committed with the macOS build and input-source ids it came from;
  re-running the job reproduces it.
+ Every character the app offers a macOS device comes from that map, and a
  character it lacks is reported as unsupported.
+ `just check` stays green on Linux; the macOS job needs only the workflow.
+ The divergence from the XKB rows is recorded in the map, not implicit.

== Non-goals

- Windows AltGr (tracked separately).
- Composing through macOS dead keys beyond what a table can express.
- Detecting the host OS over USB; the device carries it.

== Files

- .github/workflows/host-layouts.yml
- scripts/layout-harness-macos.swift
- scripts/layout-map-macos.tsv (generated)
- scripts/layout-positions.tsv
- scripts/generate-layouts.py
- android/proto/src/main/resources/layouts.txt (generated)
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt
- docs/development.md

== Risks

- macOS ships several input sources per language and their Option maps
  differ; the harness pins the source id and commits sample rows, so a
  wrong pick fails loudly instead of recording the wrong table.
- A runner image's macOS build moves; the map names the build it was
  generated on and the job re-run is how it refreshes.
