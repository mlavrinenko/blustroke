#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Adopt duplication checking for Kotlin",
  priority: 5,
  tags: ("android", "tooling"),
  status: done(2026, 9, 23)[landed in fcce8e9],
)

== AS-IS

+ `just check-dry` runs jscpd over the Rust tree only
  (`jscpd --no-tips -k 70 -f rust --exit-code 1 src tests proto/src`).
+ Nothing scans `android/app/src/main/java/` or its tests, so a copied
  block of Kotlin passes `just check` unnoticed; the diarization
  speaker paths drifted apart exactly that way.


== TO-BE

+ `just check-dry` also scans the Kotlin sources with a threshold
  chosen against the current tree, and fails on a new duplicate.
+ Vendored `com/k2fsa/sherpa/onnx/` and generated/build output are
  excluded, so the check stays about our code.


== Plan

+ Confirm the jscpd port's Kotlin support and token counting; try
  `-f kotlin` (or the right format name) at a threshold near 70.
+ Add the Android source and test roots with an ignore for the
  vendored sherpa API, `android/**/build/` and any generated file.
+ Run it on the tree; either fix the duplicates it finds in this turn
  or record a deliberate baseline if the list is long.
+ Update `.mmz/config.yaml` if the recipe's declared inputs change,
  then run `just outdatty-update`.


== Acceptance

+ `just check-dry` fails when a duplicated Kotlin block is introduced
  under `android/app/src/` and passes on the tree with the vendored
  sherpa sources present.
+ The recipe reports the Kotlin roots and threshold in its comment.


== Non-goals

- Rewriting the existing diarization code; this task only makes the
  gate see Kotlin.


== Files

- Justfile
- .mmz/config.yaml


== Risks

- The vendored sherpa API is a verbatim upstream copy and must stay
  excluded, or the check floods.
- The jscpd Rust port may not tokenize Kotlin yet; then the task is
  to pick another checker (detekt's duplication, PMD CPD) instead.

