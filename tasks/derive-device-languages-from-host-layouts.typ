#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Derive device languages from host layouts",
  priority: 7,
  tags: ("android", "ui"),
  status: accepted(2026, 9, 17),
  links: depends-on("rename-profiles-to-devices-and-drop-model-refs.typ"),
)

== AS-IS

Model coverage is checked against the profile's hand-picked language list;
layouts and languages are two independent pickers, so a device can claim a
language its layouts cannot type and the two drift. `scripts/layouts.tsv`
names no language, and `LayoutChoice` carries none.


== TO-BE

`scripts/layouts.tsv` gains a language column, `just layouts` emits it as a
`language=<tag>` line in `layouts.txt`, and `LayoutData`/`LayoutChoice` carry
the tag. A device's languages are the ordered distinct languages of its
built-in layouts; model resolution and second-pass eligibility compare
against that list, and a custom layout contributes no language (unknown
never blocks activation).


== Plan

+ Add the language column to `scripts/layouts.tsv`, parse it in
  `scripts/generate-layouts.py`, regenerate `layouts.txt` and hold the
  format in the parser test.
+ Read the tag in `Layouts.parse` and expose it on `LayoutChoice`.
+ Replace the stored language list with `deviceLanguages(device, layouts)`
  and rewrite `resolveDeviceModel` and the second-pass guard on top of it.
+ JVM tests for derivation order, fallback resolution and unknown layouts,
  then `just check` (regenerates and compares `layouts.txt`).


== Acceptance

+ `just layouts-check` passes with the new column and a hand-edited asset
  fails it.
+ A device with ru+us layouts resolves Russian-first models; a device with
  only a custom layout resolves through the fallback and never refuses.
+ Tests pin the two orderings and the unknown case.
+ `just check` is green.


== Non-goals

- A language tag on custom user layouts.
- Transliteration for languages no layout can type.


== Files

- scripts/layouts.tsv
- scripts/generate-layouts.py
- android/proto/src/main/kotlin/com/blustroke/proto/Layouts.kt
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt


== Risks

- The asset format is pinned by the golden vectors only for the `us`
  mappings; a stray `language=` line must not reach a mapping row.

