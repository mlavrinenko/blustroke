#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support Windows AltGr host layouts",
  priority: 4,
  tags: ("android",),
  status: blocked(
    2026,
    9,
    19,
  )[needs a real Windows host: a local VM or the GitHub runner, and the runner needs these commits pushed],
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
    "resolve-per-os-layout-maps-by-device-os.typ",
    "support-macos-option-host-layouts.typ",
    "carry-the-host-os-on-each-device.typ",
  )[surfaced by the generator; the resource a divergent capture fills; the same harness; the OS key if rows diverge],
)

== AS-IS

`LayoutCatalog` resolves a Windows device through `layouts-windows.txt` when
the build ships one, and none has been captured. The de/fr/es level-3 rows
are the XKB ones on the assumption that Windows AltGr — Ctrl+Alt through its
own driver tables — agrees with XKB; nothing records whether it does.

== TO-BE

Windows is checked. A `workflow_dispatch` job on the repo's `windows-latest`
runner (or `just host-layouts-windows` on any Windows box) walks every
position and modifier level through `ActivateKeyboardLayout` plus
`ToUnicodeEx`, labels each key through the asset's `us` section, and either
records that the XKB rows hold on the named build — no map committed — or
writes `android/proto/src/main/resources/layouts-windows.txt` so Windows
devices resolve through it.

== Plan

+ Write the harness (PowerShell or a small C\# tool) and a
  `just host-layouts-windows` recipe: activate each layout, map scancodes to
  virtual keys, call `ToUnicodeEx` with the Ctrl+Alt state for AltGr and
  Shift for level 2, and label keys through the `us` section.
+ Compare row by row against the base sections. Equal: record the verdict
  and the Windows build in `docs/development.md` and commit no map.
  Different: write `layouts-windows.txt` with the build in its header.
+ Add the `workflow_dispatch` job on `windows-latest` that runs the same
  recipe.
+ Run it, commit whatever it produced, and verify the level-3 characters
  (`@`, `€`) type through the resolved table.

== Acceptance

+ The Windows driver's output for every de/fr/es level-3 chord is compared
  and recorded: holds on a named build, or a committed map.
+ A Windows device types through the committed map when there is one and the
  base map otherwise; Linux is unchanged.
+ `just check` stays green.

== Non-goals

- macOS Option (tracked separately).
- Dead-key composition on Windows.
- Per-app input modes; the check reads the driver tables directly.

== Files

- .github/workflows/host-layouts.yml
- Justfile
- scripts/layout-harness-windows.ps1
- android/proto/src/main/resources/layouts-windows.txt (only if rows diverge)
- docs/development.md

== Risks

- A runner image may carry a different driver version than bare metal; the
  verdict or map names the build, and the runner image is the pinned
  reference.
- Labelling keys through the `us` section assumes the US positions; an
  outlier key is reported by the harness rather than guessed.
