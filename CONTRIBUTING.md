# Contributing to blustroke

Building, testing and flashing are in [docs/development.md](docs/development.md);
this file is the conventions a change must follow.

## Code Style

All clippy lints are set to `deny` level — the project will not compile with violations.

Key restrictions:
- No `unwrap()` — use `?` operator or `anyhow`/`thiserror` error handling
- No `todo!()`, `unimplemented!()`, `unreachable!()` — handle all cases
- No `unsafe` code
- No wildcard imports (`use foo::*`)
- No single-character variable names (minimum 2 characters)
- Functions: max 70 lines, max 5 arguments, max cognitive complexity 20

## Error Handling

- Use `anyhow::Result` for application-level code (binaries, CLI)
- Use `thiserror::Error` for library error types that callers will match on
- Propagate with `?`; never `unwrap()` or `expect()`

## Project Structure

Keep `main.rs` as a thin entry point — argument parsing, logger init, and a call into
library code. All logic belongs in `lib.rs` (and its modules). `main.rs` is excluded from
coverage, so anything there is untested by default.

## Firmware Workspace

`firmware/` is a separate `no_std` Cargo workspace for the nRF52840 dongle, built only
for `thumbv7em-none-eabi` with its own `memory.x` (`0x1000` app region, ending at
`0xDE000`; the two pages before the Open Bootloader, `0xDE000..0xE0000`, are the
bond store). The dev shell supplies the target `rust-std` through
[rust-overlay](https://github.com/oxalica/rust-overlay), pinned to nixpkgs' rustc, and
the libclang the Nordic controller crates' `bindgen` step loads via `LIBCLANG_PATH`.
Build with `just fw build` (debug) or `just fw release`, which `just fw flash`
builds; both `cd` first, since cargo reads `.cargo/config.toml` from the working
directory, so `--manifest-path` from the root drops the target and `-Tlink.x`. Outside the root workspace, its `just check` arms are `just fw fmt`, `just fw clippy` and `just fw machete`; there is no firmware test arm.

## Testing

- Unit tests live inline in a `#[cfg(test)] mod tests` block next to the code they exercise.
- CLI and integration tests live in `tests/it/` and drive the built binary with
  [`assert_cmd`](https://docs.rs/assert_cmd) + [`predicates`](https://docs.rs/predicates)
  (see `tests/it/cli.rs`). They link into one `it` binary: a new file needs a
  `mod` line in `tests/it/main.rs`, and a file directly in `tests/` would build
  an executable of its own.
- Run the full suite with `just test` — [cargo-nextest](https://nexte.st), one
  process per test, so a panic or a hang is isolated; a green run prints its
  summary and a failure prints in full. `just cover` instruments the same
  runner, and both read the output level from `.config/nextest.toml`. There is
  no doctest pass until a crate grows a doctest.
- As a file approaches the linecop limit, `just fix-check` ejects its inline
  `#[cfg(test)]` module into a sibling `_tests.rs` file via
  [ejectest](https://github.com/mlavrinenko/ejectest), driven by `linecop --baseline`.
  This keeps source files under the limit and the tests inline.
- Kotlin is linted by ktlint and detekt (`just android lint`, a `just check`
  arm) and compiles with `allWarningsAsErrors`; `just android fmt` fixes.
- The Android `:proto` codec mirror is a plain `kotlin("jvm")` module — no SDK
  or device; `just android test` reads the same `proto/testdata/vectors.txt`
  corpus as the Rust suite, so a wire-format change fails on either side.

## Code Coverage

Minimum 70% line coverage enforced via `cargo-llvm-cov`. Run `just cover` to check.
llvm-cov merges the profraw of child processes, so subprocess-based e2e tests
attribute correctly — unlike tarpaulin, which misses them.
`main.rs` is excluded from coverage — keep it thin and move testable logic to `lib.rs`.

## CRAP Gate

`just crap` scores each function by the Change Risk Anti-Patterns metric
(cyclomatic complexity weighted by test coverage) and fails above 30. A global
coverage threshold can stay green while one branchy, untested function rots;
CRAP catches that. It reads `target/coverage/lcov.info`, so run `just cover`
first (CI and `just validate` chain them), and it refuses an lcov older than
the sources rather than scoring it as 0% covered; firmware is excluded (no
host-runnable tests). A green run prints only rows at or above the threshold.
Fix a flagged function by adding tests or reducing its branching. Tune the
threshold per repo via `--threshold` or `.cargo-crap.toml`.

## File Size Limits

- Rust files: 500 lines max
- Markdown files: 200 lines max

When a file exceeds the limit, split it into modules or separate documents.
The living documents — `CHANGELOG.md`, `ROADMAP.md`, `AGENTS.md` and
`android/README.md` — carry recorded ceilings in
[.linecop.yaml](.linecop.yaml): they grow by appending a real entry, phase or
capability and read as one page, so splitting them by topic scatters the place
a reader looks. The first three sit at 300; `CHANGELOG.md` is append-only
until 0.1.0 ships and entries freeze into per-release files, so it gets 400
until then. `CONTRIBUTING.md` itself stays at 200. `just check-file-size`
(linecop) enforces these, and the limits are deliberately not raised wholesale.

## Dependency Drift

[outdatty.yaml](outdatty.yaml) declares groups that couple `source` files to the
`dependents` that must stay in sync with them — for example, CLI code to the docs
that describe it. `just check` runs `outdatty check`, which fails when a source
changed but its dependents were not re-confirmed.

After editing a source, review the listed dependents, update them as needed, then
run `just outdatty-update` to record the new state into `outdatty.lock` and commit
it. Add or adjust groups whenever you introduce files that must move together.

## Memoized Gates

Every arm of `just check` runs as `just mmz <subgate>`, which is
`mmz just <subgate>`. [mmz](https://github.com/mlavrinenko/mmz) hashes the rule's
declared inputs and skips the command when they are byte-for-byte identical to
the last run that *succeeded*, so a no-op `just check` re-run costs nothing and a
one-file change re-runs only the arms that declare that file.

Rules and their input scopes live in [.mmz/config.yaml](.mmz/config.yaml). Things
worth knowing:

- Adding an arm to `just check` means adding its rule to that manifest. mmz's
  default `strict` setting rejects an invocation matching no rule (and one whose
  rule resolves to zero files), so a missing rule is an error, not a silent pass.
- Rule names match by prefix on whole argv tokens. `just test` is `match: exact`
  so a filtered `just test <filter>` can never record the full-suite identity.
- Rules tagged `gate` are the gate set: `mmz --is-fresh --tag gate` asserts every
  one already passed against this worktree and runs nothing. That is what the
  pre-commit hook checks (see Git Hooks below), and what to wire into a task
  tracker's close gate. `just cover` and `just crap` are untagged — memoized,
  but never blocking. A tag matching no rule asserts nothing and passes
  vacuously, so any new gate arm must carry the `gate` tag to be covered.
- There is no `--force`. To re-run a fresh rule, touch one of its inputs or
  delete its record under `.mmz/cache/` (gitignored via `.mmz/.gitignore`).
- `just status` (`mmz --status`) prints every rule's freshness as a table — what
  a `just check` would re-run, and whether the pre-commit hook would pass now.
- A brand-new clone has no `Cargo.lock`; cargo writes it during the first
  `just check`, so the arms that declare it record a pre-lock digest and miss
  once more on the second run. A no-op re-run is a full hit from the third on;
  that first miss is not a broken cache.

## Copy-Paste Gate

`just check-dry` runs [jscpd](https://github.com/kucherenko/jscpd) over every
Rust tree (`src`, `tests`, `proto/src`, `firmware/src`) and the Kotlin app at
>=60 tokens. Kotlin skips comments and imports and ignores the vendored sherpa
API and build output. Extract a helper; never shuffle tokens to lose the scent.

## Dependency Audits

`just deny` runs `cargo-deny` over advisories, the license allow-list, and
dependency bans, in both the root and firmware workspaces. It is deliberately
not part of `just check`: it fetches the advisory database, so it needs network
and would make an offline commit fail. CI runs it in its own job.

The policy lives in [deny.toml](deny.toml). A dependency under a license not in
`licenses.allow` fails the check — add one deliberately, not to silence a
finding. Keep the file in cargo-deny's current schema: a retired key (the old
`advisories.vulnerability`, `licenses.copyleft`, ...) is rejected outright and
fails the whole check rather than being ignored.

`just outdated` (cargo-outdated) lists dependencies with newer versions
published. Also network-bound, and deliberately not a gate — an upstream release
is not a reason for CI to go red. Unrelated to `just outdatty-check` above,
which is about doc drift rather than dependency versions.

## MSRV

The `rust-version` field in `Cargo.toml` declares the minimum supported Rust
version. CI verifies it compiles on that version in a separate job.

## Mutation Testing

`cargo-mutants` helps find assertion gaps by injecting bugs and checking that
tests catch them. Two recipes:

- `just mutants-diff` — sweeps only mutants touched by this branch's diff
  against `main` (the daily driver).
- `just mutants` — full-file sweep (a dev aid, never a gate).

A surviving `MISSED` mutant is a real assertion gap: a line covered but not
pinned by any assertion.

## Git Hooks

The hook lives at `.githooks/pre-commit` and is tracked by git, so clones get
it without a copy step. `just install-hooks` runs
`git config core.hooksPath .githooks` (idempotent); the dev-shell `shellHook`
runs that recipe on entry, so a fresh clone's first `nix develop` wires the
hook and edits to the tracked file take effect live.

The hook runs `mmz --is-fresh --tag gate` — a freshness assertion that checks
every gate-tagged rule in `.mmz/config.yaml` already passed against this
worktree, running nothing of its own. It is cheap enough for every commit.
Bypass a single commit with `git commit --no-verify`.

## Submitting Changes

1. Run `just check` before submitting — it runs clippy, tests, file size, and drift checks
2. Run `just fmt` to format code
3. Ensure `just cover` meets the 70% threshold
