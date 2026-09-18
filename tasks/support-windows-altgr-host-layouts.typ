#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support Windows AltGr host layouts",
  priority: 4,
  tags: ("android",),
  status: proposed(2026, 9, 14),
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
    "support-macos-option-host-layouts.typ",
    "carry-the-host-os-on-each-device.typ",
  )[surfaced by the generator; the same runner harness; the OS key if the rows diverge],
)

== AS-IS

`layouts.txt` is generated from Linux XKB data alone: every level-3 mapping
is the XKB one and every AltGr chord is emitted as HID RALT (0x40). Windows
turns right Alt into Ctrl+Alt and composes through its own driver tables,
so the de/fr/es level-3 rows are believed to agree with XKB but nothing
records that, and a row that diverges would mistype on a Windows host.

== TO-BE

Windows is a checked target. A `workflow_dispatch` job on the repo's
`windows-latest` runner walks every position and modifier level through
`ActivateKeyboardLayout` plus `ToUnicodeEx` over the driver's own tables
and writes `layout-map-windows.tsv` with the Windows build in its header;
the generated `us` map labels each virtual key with its HID position, so
the result is keyed the way the asset is. If the map matches the XKB one,
the verdict and the build are recorded beside the corpus and the asset is
unchanged; if not, the map is committed and emitted as the Windows section.

== Plan

+ Reuse the macOS task's harness pattern, Windows only: enumerate the
  layout's scancodes, map them to virtual keys, and call `ToUnicodeEx` with
  the Ctrl+Alt state for AltGr and Shift for level 2.
+ Label each key through the generated `us` map, which turns a character
  into the HID position that types it, so the map is keyed by usage.
+ Run the job; compare row by row with the XKB map. Equal: record the
  verdict and the build next to `scripts/layout-chords.tsv` and close with
  no asset change. Different: commit `layout-map-windows.tsv` and emit it
  as the Windows section, resolved by the device's OS like macOS.
+ Verify on the runner: the de/fr/es level-3 rows (`@`, `€`, the letters)
  compose from the emitted map.

== Acceptance

+ The Windows driver's output for every de/fr/es level-3 corpus chord is
  compared and the verdict recorded: holds on a named build, or a
  committed Windows map.
+ Every level-3 character the app offers a Windows device types correctly
  or is reported unsupported.
+ `just check` stays green; the Windows job needs only the workflow.

== Non-goals

- macOS Option (tracked separately).
- Dead-key composition on Windows.
- Per-app input modes; the check reads the driver tables directly.

== Files

- .github/workflows/host-layouts.yml
- scripts/layout-harness-windows.ps1
- scripts/layout-map-windows.tsv (generated, only if rows diverge)
- scripts/generate-layouts.py
- android/proto/src/main/resources/layouts.txt (generated)
- docs/development.md

== Risks

- A runner image may carry a different driver version than bare metal; the
  map names the build, and the runner image is the pinned reference.
- Labelling keys through the `us` map assumes the US positions; an outlier
  key is reported by the harness rather than guessed.
