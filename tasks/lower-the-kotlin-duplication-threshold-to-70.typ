#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Lower the Kotlin duplication threshold to 70",
  priority: 5,
  tags: ("android", "tooling"),
  status: done(2026, 9, 23)[landed in fbe1988],
)

== AS-IS

`just check-dry-app` runs jscpd over the Kotlin roots with
`--skip-comments -k 150`. The 150 was measured against this tree: shared
Compose import blocks repeat up to ~130 tokens, so a lower bar buried the
signal. Rust runs at 70, and at 70 the Kotlin tree reports 33 clones,
nearly all of them import sequences, with the real ones mixed in. The two
languages sit on different bars because imports — not code — padded the
Kotlin token stream.


== TO-BE

Kotlin runs at `-k 70` like Rust. Import lines are dropped from matching
with `--ignore-pattern '(?m)^\s*import\b.*$'`: an import cannot be
deduplicated, and the gate exists for copied code, not copied imports.
Every clone the 70-token bar reports on the tree is refactored into a
shared helper, with no exclusion or baseline beyond the vendored sherpa
API and Gradle output. The recipe comments and CONTRIBUTING.md state the
threshold and the import exclusion.


== Plan

+ Re-run the Kotlin arm at `-k 70` with imports ignored and list the
  clones. Done: 9 clones, all extractable.
+ Extract what they point at: `SegmentBuffer` for Diarization/SecondPass,
  a local `runPasses` in DictationController, `OverflowMenu`,
  `EditDeleteButtons`, `EditorButtons` and `ModifierToggleChip` in
  `ui/Components.kt`, one confirm dialog for the two Sessions dialogs,
  and helpers in DiarizationTest/SessionAudioTest.
+ Flip the recipe to `-k 70` with the import ignore; update the recipe
  comments, `.mmz/config.yaml` and CONTRIBUTING.md; run
  `just outdatty-update`.
+ Prove it: `just check-dry` green on the tree, red on a temporarily
  copied Kotlin block, then `just android test` and `just fix-check`.


== Acceptance

+ `just check-dry` passes on the tree with Kotlin at `-k 70`, the
  vendored sherpa API and `build/` ignored.
+ Injecting a duplicated Kotlin block under `android/app/src/` makes it
  fail.
+ The recipe comment and CONTRIBUTING.md state 70 and the import
  exclusion.
+ `just android test` passes, including tests for the extracted helpers.


== Non-goals

- Lowering the Rust threshold, or loosening the sherpa/build ignores.
- Behaviour changes: the extracted code keeps the same semantics.


== Files

- Justfile
- .mmz/config.yaml
- CONTRIBUTING.md
- android/app/src/main/java/com/blustroke/app/
- android/app/src/test/java/com/blustroke/app/


== Risks

- The import regex must not blank real code: `(?m)^\s*import\b.*$` anchors
  at line start, and Kotlin imports appear only in the import block.
- The UI extractions touch screens the JVM tests cannot render, so the
  call sites need review by inspection.

