#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Gate Android compilation and detekt",
  priority: 6,
  tags: ("tooling", "android"),
  status: done(2026, 9, 13),
)

== AS-IS

`just check` lints the Kotlin (ktlint) but never compiles it; the compile
gate is the manual `just android-check`, so a warning can still land between
runs, and CI has no Android job at all. ktlint sees style and the compiler
sees warnings, but neither sees an unused private member, an empty function
block or a swallowed exception.


== TO-BE

`just check` gains an `android-compile` arm — the Gradle compile with
`allWarningsAsErrors`, which needs the Android SDK but runs nested in the
android dev shell and is memoized like every other arm — and a dedicated
`android` CI job runs the JVM tests so Android has continuous coverage
independent of the check job. detekt is the second Kotlin linter, run by
`just lint-kotlin` beside ktlint, with a committed `detekt.yml` that keeps
only rules the tree satisfies and fixes whatever they report.


== Plan

+ Add `android-compile` to the Justfile and its rule to `.mmz/config.yaml`,
+ then to `just check`; confirm the arm fails on an injected warning and is
+ skipped when inputs are unchanged.
+ Add an `android` CI job (nix installer + cache, then `just android-test`),
+ pinned to the same action SHAs the other jobs use.
+ Add detekt to both dev shells, wire it into `lint-kotlin`, run it over the
+ tree and write `detekt.yml` for the rules worth keeping; fix the findings.
+ Prove both directions with an injected finding, update the docs, and run
+ `just check`/`just fix-check` green.


== Acceptance

+ `just check` runs the Kotlin compile and fails on a warning, locally and in
+ CI's check job.
+ A new `android` CI job runs the JVM tests.
+ `just lint-kotlin` runs ktlint and detekt; a detekt finding fails it, and
+ the committed config leaves the current tree clean.
+ `just check`, `just fix-check` and `just android-test` green.


== Non-goals

- detekt's type-resolution rules; the CLI runs without the classpath.
- A baseline file; findings are fixed or the rule is disabled on purpose.


== Files

- Justfile
- .mmz/config.yaml
- .github/workflows/ci.yml
- flake.nix
- detekt.yml
- AGENTS.md
- CONTRIBUTING.md
- CHANGELOG.md


== Risks

- detekt's default ruleset needs curation or the tree drowns in findings.
- The compile arm makes `just check` require the Android shell on a cold
- cache; CI's check job pays the SDK fetch once per cache generation.


== Progress

2026-09-13: landed. `just android-compile` is the second Kotlin arm of
`just check`: `:proto:compileTestKotlin`, `:app:compileDebugUnitTestKotlin` and
`:moonshine:compileDebugKotlin` with `allWarningsAsErrors` set in every module,
entering the android shell itself so the check job starts from the default
shell. Verified by injecting an always-false condition: `just check` failed
with `android-compile` as the failing arm and passed after removal. The rule is
memoized on `android` + `gates-meta`, so an unchanged tree skips the Gradle
call. A new `android` CI job (same nix installer and cache pins as the other
jobs) runs `just android-test`, so the JVM tests no longer ride another job.

detekt 1.23.8 runs from both dev shells as the second linter: `just
lint-kotlin` is ktlint plus `detekt --build-upon-default-config --config
detekt.yml`, and the `kotlin-style` scope covers both config files.
`detekt.yml` keeps the default ruleset and switches off only what fights the
deliberate shape of the tree — complexity metrics, Compose function naming,
magic numbers, return counts, multi-break loops, `TooGenericExceptionCaught`
and `ThrowsCount` — each with its reason. Its first run's real findings are
fixed: an unused `lastMessage` and `stored`, an unused `framesOf` test helper,
an unused `Transcript.live`, the unused `usePreWord`/`usePostWord` parameters
of `Commands.validate`, a swallowed `SecurityException` in `DongleLink`, a
`throw IllegalStateException` in a test, and `Destination` moved out of
`AppShell.kt`. Verified with an injected unused private property: `just
lint-kotlin` failed on `UnusedPrivateProperty` and passed after removal.
`just check`, `just fix-check` and `just android-test` green; CONTRIBUTING
stays at its 200-line cap.
