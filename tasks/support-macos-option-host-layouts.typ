#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support macOS Option host layouts",
  priority: 4,
  tags: ("android",),
  status: proposed(2026, 9, 14),
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
  )[surfaced by the xkb generator's per-OS gap],
)

== AS-IS

`layouts.txt` is generated from Linux XKB data alone. On macOS the same
HID chord is interpreted against the macOS layout: Option is its own
modifier and many Option+key chords are dead keys or compose different
characters than XKB's level 3. The asset's `us` and `ru` rows happen to
type, but its de/fr/es AltGr rows describe Linux, and nothing in the
tree records where macOS diverges.


== TO-BE

macOS hosts are a checked target: the divergence between the XKB tables
and the macOS Option tables is recorded where the generator reads it,
and a macOS user with any listed profile either types the asset's
characters or gets a macOS-specific table that supplies them. A
character macOS cannot express through a plain HID chord is reported,
never mistyped.


== Plan

+ Compare the asset's chords against macOS Option output for each listed
+ layout, and record the rows that differ.
+ Decide whether the difference is an overlay on the generated table or
+ a separate macOS table, and encode that next to the corpus.
+ Verify on a macOS host: dictate one sentence per layout and compare
+ the typed characters with the asset's rows.


== Acceptance

+ The XKB-to-macOS Option divergence is recorded, not implicit.
+ Every character the app offers for a macOS profile types correctly, or
+ is reported as unsupported by the asset.
+ `just check` stays green.


== Non-goals

- Windows AltGr (tracked separately).
- Composing through macOS dead keys beyond what a table can express.


== Files

- scripts/layout-chords.tsv
- scripts/generate-layouts.py
- docs/development.md


== Risks

- No macOS host in the dev loop; verification needs a borrowed machine,
- and the macOS layout version can move between releases.

