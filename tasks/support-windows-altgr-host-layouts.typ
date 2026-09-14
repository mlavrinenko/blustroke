#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Support Windows AltGr host layouts",
  priority: 4,
  tags: ("android",),
  status: proposed(2026, 9, 14),
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
  )[surfaced by the xkb generator's per-OS gap],
)

== AS-IS

`layouts.txt` is generated from Linux XKB data alone, so every level-3
mapping is the XKB one and every AltGr chord is emitted as HID RALT
(0x40). Linux reads that as AltGr and `scripts/layout-chords.tsv` proves
the de/fr/es level-3 rows on a Linux host only. Windows' AltGr is
Ctrl+Alt on the right Alt key and its driver tables are not XKB, so a
level-3 character (`@` on de, `€` on de/es) may compose differently or
not at all, and nothing in the tree records the divergence.


== TO-BE

Windows hosts are a checked target for the level-3 mappings: the
divergence between the XKB level-3 table and the Windows driver table is
recorded where the generator reads it, and either the generated rows are
confirmed to hold on Windows or a Windows-specific correction is
emitted. A Windows user with a de/fr/es profile types every level-3
character the asset lists.


== Plan

+ Enumerate the level-3 rows in `scripts/layout-chords.tsv` and record
+ the Windows driver's output for the same chord (AltGr = right Alt).
+ Decide whether the XKB rows hold on Windows or a per-OS overlay is
+ needed, and encode that decision next to `scripts/layout-chords.tsv`.
+ If rows differ, add the Windows correction to the generator and pin it
+ with corpus rows.
+ Verify on a Windows host: one de/fr/es sentence with `@`, `€` and the
+ level-3 letters types as the asset promises.


== Acceptance

+ The XKB-to-Windows level-3 divergence is recorded, not implicit.
+ Every level-3 chord the asset lists for de, fr and es is verified on a
+ Windows host, or a Windows-specific table supplies the characters it
+ does not match.
+ `just check` stays green.


== Non-goals

- macOS Option (tracked separately).
- Dead-key composition on Windows.


== Files

- scripts/layout-chords.tsv
- scripts/generate-layouts.py
- docs/development.md


== Risks

- No Windows host in the dev loop; verification may need a borrowed
- machine or a VM, and a VM's driver table may not match a bare-metal one.

