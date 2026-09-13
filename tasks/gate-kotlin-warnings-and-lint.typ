#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Gate Kotlin warnings and lint",
  priority: 6,
  tags: ("tooling", "android"),
  status: done(2026, 9, 13),
)

== AS-IS

Kotlin builds print warnings nobody reads: a dead `mods == null` check sat in
`DictationService.sendChord` since `Mods.fromBits` became non-null. There is
no Kotlin linter at all, and `just check` has no Kotlin arm — the Android
compile needs the multi-hundred-MB SDK the default shell deliberately avoids
and CI has none.


== TO-BE

Every Kotlin module compiles with `allWarningsAsErrors`, so `just
android-build`, `just android-test`, `just android-install` and `just
android-probe` fail on the first warning. ktlint is the Kotlin linter from the
dev shell; `just lint-kotlin` is a `just check` arm (cheap, no SDK) and `just
fmt-kotlin` fixes what it reports. `just android-check` chains lint and the
Gradle compile for Android work. AGENTS.md states the split: the lint arm is
in `just check`; the compile arm is not, because the default shell and CI
carry no Android SDK.


== Plan

+ Add `allWarningsAsErrors` to `:app`, `:moonshine` and `:proto` compiler
+ options; compile and fix or delete every warning.
+ Add `pkgs.ktlint` to both dev shells and an `.editorconfig` if a rule needs
+ tuning; run it over the tree and fix the findings.
+ Add `just lint-kotlin`, `just fmt-kotlin` and `just android-check`, the
+ mmz rule and the `just check` arm; record the policy in AGENTS.md.
+ Prove both directions: inject an unused import and a warning, watch the
+ lint and compile fail, then remove them.


== Acceptance

+ A Kotlin warning fails `just android-build`/`just android-test` (verified by
+ injecting and removing one).
+ A ktlint finding fails `just check`; `just fmt-kotlin` is idempotent and
+ leaves the tree clean.
+ `just check`, `just android-test` and `just android-build` are green with no
+ warnings printed.


== Non-goals

- Detekt's deeper rules; ktlint plus the compiler is the enforcement pair.
- An Android CI job; the check job stays SDK-free until it is asked for.


== Files

- android/app/build.gradle.kts
- android/moonshine/build.gradle.kts
- android/proto/build.gradle.kts
- flake.nix
- Justfile
- .mmz/config.yaml
- AGENTS.md
- CONTRIBUTING.md
- CHANGELOG.md


== Risks

- Vendored sherpa Kotlin and the Compose plugin may warn; each needs a
- deliberate answer, not a blanket suppression.
- ktlint 1.8 may restyle files; the finding set has to be reviewed, and a
- conflict with the hand style is a config question, not a mass rewrite.


== Progress

2026-09-13: landed. Every Kotlin module (`:app`, `:moonshine`, `:proto`)
compiles with `allWarningsAsErrors`; the first strict build found two dead
`Mods.fromBits(...) == null` checks: `DictationService.sendChord`'s null
branch was unreachable, and `Commands.parseStep` now rejects a modifier field
wider than the HID byte instead of silently masking it. Verified by injecting
an always-false condition: `just android-build` and `just android-test` both
failed with `warnings found and -Werror specified`, and pass again after
removal.

ktlint 1.8.0 (pinned nixpkgs, from both dev shells) is the linter.
`.editorconfig` exempts backtick test names and PascalCase Compose functions
from function-naming and disables ktlint for the vendored `com/k2fsa` API; the
one-time `ktlint -F` formatted the tree. `just lint-kotlin` is a `just check`
arm (inputs `android` + a new `kotlin-style` scope + `gates-meta`), `just
fmt-kotlin` fixes and feeds `just fix-check`, and `just android-check` chains
the lint with a Gradle compile of every source set. The compile arm stays out
of `just check` because the default shell and CI's check job carry no Android
SDK. Verified with a wildcard import: `just check` failed on
`no-wildcard-imports` and passes after removal. `just fix-check`,
`just android-check` and `just android-test` are green.
