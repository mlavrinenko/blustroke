set quiet := true

# Shell for every non-shebang recipe line. `-e` aborts the line at its first
# failing command, `-o pipefail` makes a failure anywhere in a pipeline count
# (neither holds in just's default `sh -cu`), so recipes need no per-recipe
# `set -eo pipefail` preamble. No `-u`: recipe bodies interpolate `{{ }}`
# values and read optional env overrides, where an unset name should expand
# empty, not abort. Note that just runs each recipe LINE in a fresh shell —
# a recipe needing one shell across several lines (a variable read back
# later, a `trap`) lives in a `scripts/` script instead. Each module sets its
# own shell: a submodule does not inherit settings.
set shell := ["bash", "-eo", "pipefail", "-c"]

# Keep `#` lines inside a plain recipe in the justfile instead of handing each
# one to its own throwaway shell. Shebang recipe bodies are untouched.
set ignore-comments := true

# This file is the project-wide CLI: the gate set and its memoization, the
# formatters, the coverage and release aids, and `fetch`. Domain recipes live
# in `.just/` by module and are reached as subcommands — `just android build`,
# `just dongle scan`, `just fw flash`, `just device click` — so each recipe has
# exactly one name. Any shell body longer than five lines lives in `scripts/`.
# Keep `just check`, `just test` and the rest of the root names stable: docs,
# CI, the pre-commit hook and mmz's rule identities (`just <recipe>` in
# .mmz/config.yaml) all name them.
#
# Every recipe carries a one-line doc comment directly above it: `just --list`
# prints the LAST line of the block, so a blank line closes the block. Keep the
# doc one complete sentence saying what the recipe does; further commentary,
# mechanics or rationale goes above it, separated by that blank line.

# Build, lint and install the Android app, and fetch the pinned STT payloads it runs on.
mod android '.just/android.just'
# Drive the attached phone over adb.
mod device '.just/device.just'
# Type through the dongle and diagnose its Bluetooth link.
mod dongle '.just/dongle.just'
# Build, flash and diagnose the nRF52840 firmware workspace.
mod fw '.just/firmware.just'

# List every recipe, `.just/` modules included — the one-command orientation.
default:
    @just --list --list-submodules

# --- environment -------------------------------------------------------------

# The state root is the primary checkout's var/state, never a worktree: an
# AVD, a keystore or a 2.7 GB NDK cache that lives in a worktree dies with
# `just land`. `just doctor` asserts that, and that the device is unambiguous.

# Check the shared state root, the keystore, the AVD and the attached device.
doctor:
    scripts/android-doctor.sh

# --- gate set ----------------------------------------------------------------

# Run fixes, then all checks.
fix-check: eject clippy-fix fmt (android::fmt) check

# Run all checks in parallel (fmt + clippy + tests + unused deps + Kotlin lint
# + Kotlin compile + the app's user-visible text + file size + drift +
# copy-paste + privacy + secrets, each also for the separate firmware
# workspace).

# Run all checks in parallel.
[parallel]
check: (mmz "fmt-check") (mmz "clippy") (mmz "test") (mmz "machete") \
       (mmz "android lint") (mmz "android compile") (mmz "android labels-check") \
       (mmz "check-file-size") (mmz "check-dry") (mmz "privacy-check") \
       (mmz "secrets-check") (mmz "outdatty-check") (mmz "layouts-check") \
       (mmz "fw fmt") (mmz "fw clippy") (mmz "fw machete")

# Wrap a just recipe in mmz: `just mmz fmt-check` runs `mmz just fmt-check`. The
# double hop makes mmz the cache identity (rule name `just <recipe>` in
# .mmz/config.yaml), uniform across every sub-gate of `just check`. `just test
# <filter>` (a developer query, no `mmz`) bypasses this recipe and stays plain
# `cargo nextest` with ARGS — and the `just test` rule is `match: exact`, so
# even a stray `just mmz test <filter>` cannot record the full-suite identity
# off a filtered subset.
#
# `[no-exit-message]`: on a miss mmz prints its own reason, and just's
# `error: Recipe 'mmz' failed` line above the real output only buries it.

# Run a just recipe through mmz's memoization.
[no-exit-message]
mmz *ARGS:
    mmz just {{ ARGS }}

# Show each memoized rule's freshness — i.e. which arms of `just check` would
# actually re-run, and whether the pre-commit hook's `mmz --is-fresh --tag
# gate` would pass right now. Reads mmz's records; runs no gate.

# Show each memoized rule's freshness.
status:
    mmz --status

# Fail if a source changed without its dependents being re-confirmed.
outdatty-check:
    outdatty check

# Re-confirm dependency groups: record current hashes into outdatty.lock.
outdatty-update:
    outdatty update

# Adding a layout is a row in scripts/layouts.tsv, never a Kotlin or Rust table.

# Regenerate the app's layout asset from pinned xkb data.
layouts:
    python3 scripts/generate-layouts.py

# Fail when the committed asset no longer matches the generator's output, so a
# hand-edit or a stale asset cannot ride a cached pass.

# Fail on a stale generated layout asset.
layouts-check:
    python3 scripts/generate-layouts.py --check

# Run tests only. nextest is the gate: one process per test, so a panic or a
# hang is isolated, and `status-level = "fail"` makes a green run print its
# summary while a failure still prints in full. The flag below is redundant
# beside `.config/nextest.toml` and kept deliberately: `cargo llvm-cov nextest`
# (just cover) ACCEPTS and IGNORES `--status-level`, so the profile file is the
# only place both runners read it, and the flag keeps this bare command
# self-describing.
#
# Deliberately no doctest pass: the tree carries none. A crate that grows one
# adds its `cargo test --doc` pass then, so nothing stops being tested unseen.

# Run the workspace test suite through nextest.
[positional-arguments]
test *ARGS:
    cargo nextest run --workspace --status-level fail "$@"

# Run clippy only.
clippy:
    cargo clippy --workspace --all-targets -q -- -D warnings

# The `--allow-dirty`/`--allow-staged` flags are needed because `fix-check`
# runs this pre-commit, with a dirty tree.

# Auto-fix clippy warnings.
clippy-fix:
    cargo clippy --fix --workspace --all-targets --allow-dirty --allow-staged -- -D warnings
    cd firmware && cargo clippy --fix --allow-dirty --allow-staged -- -D warnings

# Format code.
fmt:
    cargo fmt --all
    cd firmware && cargo fmt --all

# Check that the code is formatted.
fmt-check:
    cargo fmt --all -- --check

# Check for unused dependencies.
machete:
    cargo machete

# Eject inline tests from Rust files nearing the linecop limit, so they stay
# under it without losing the inline-test workflow. Runs as part of `fix-check`.
# linecop exits 1 whenever the baseline finds anything — the normal case — and
# `--baseline` lists every tracked file at the baseline (Markdown included),
# while ejectest only handles root-workspace `./src/**/*.rs` paths. Capture its
# output ignoring the status and filter to those paths; `check-file-size`
# (plain linecop at 100%) remains the arm that fails on real violations.

# Eject inline tests from Rust files nearing the linecop limit.
eject PCT='90':
    paths="$(linecop --baseline {{ PCT }} --format paths || true)"
    printf '%s\n' "$paths" | awk '/^\.\/src\/.*\.rs$/' | ejectest apply src --files-from - --lenient

# Check for oversized files (fails if any exceed limits).
check-file-size:
    linecop

# Copy-paste gate: fail on any duplicated block across the workspace. jscpd
# (the Rust port, packaged via qahq in flake.nix) names both spans; fix a
# finding by extracting a shared helper — never by shuffling tokens until the
# detector loses the scent.
#
# Rust and Kotlin share the 60-token bar. The Rust arm spans both Rust trees,
# the host workspace and the dongle's separate `firmware/` workspace. Kotlin
# also runs with `--skip-comments` (KDoc is not code) and ignores import lines:
# `--ignore-pattern '(?m)^\s*import\b.*$'`. Shared Compose import blocks
# repeat up to ~130 tokens, but an import cannot be deduplicated, and at 60
# without the exclusion they bury the real findings. Kotlin roots:
# `android/app/src/{main,test}/java`, `android/proto/src/{main,test}/kotlin`,
# `android/moonshine/src/main/java`. The vendored `**/com/k2fsa/sherpa/onnx/**`
# API (a verbatim upstream copy) and Gradle build output are ignored, so the
# check stays about our code.
#
# `--exit-code 1` is spelled with its value: bare `--exit-code` would swallow
# the following path argument as its optional code.

# Fail on duplicated Rust and Kotlin code blocks across the workspace.
[parallel]
check-dry: check-dry-rust check-dry-app

# Fail on duplicated Rust code blocks across both Rust trees (>=60 tokens).
check-dry-rust:
    jscpd --no-tips -k 60 -f rust --exit-code 1 -r xcode src tests proto/src firmware/src

# Fail on duplicated Kotlin code blocks (>=60 tokens, imports ignored).
check-dry-app:
    jscpd --no-tips --skip-comments -k 60 -f kotlin --exit-code 1 -r xcode \
        --ignore-pattern '(?m)^\s*import\b.*$' \
        -i '**/com/k2fsa/sherpa/onnx/**' -i '**/build/**' \
        android/app/src/main/java android/app/src/test/java \
        android/proto/src/main/kotlin android/proto/src/test/kotlin \
        android/moonshine/src/main/java
        
# Privacy gate: fail on a tracked recording or a tracked text file carrying a
# live Bluetooth address, ADB/USB serial, or Nordic device id. The scan and its
# allowlist of obvious synthetic values live in scripts/privacy-check.sh; the
# policy it enforces is in AGENTS.md.

# Fail on a tracked recording or live device identifier.
privacy-check:
    scripts/privacy-check.sh

# Secret gate: gitleaks with its default ruleset over the working tree (tracked
# plus untracked-but-not-ignored), so a key is caught as it is written rather
# than only once it reaches history. Gitleaks is local (regex + entropy, no
# network, no telemetry); the mirroring that keeps it off build output lives in
# scripts/secrets-check.sh. An arm of `just check`.

# Scan the working tree for secrets with gitleaks.
secrets-check:
    scripts/secrets-check.sh

# Point git at the tracked pre-commit hook (`.githooks/pre-commit` asserts
# `mmz --is-fresh --tag gate` against the worktree, running nothing of its
# own). The dev shell runs this recipe from shellHook on entry, so a fresh
# clone's first `nix develop` wires the hook and edits to the tracked file
# take effect live (no copy to refresh). Bypass a single commit with
# `git commit --no-verify`.

# Point git at the tracked pre-commit hook.
install-hooks:
    git config core.hooksPath .githooks
    rm -f .git/hooks/pre-commit
    chmod +x .githooks/pre-commit
    echo "installed .githooks"

# `wt` puts the worktree beside this checkout and branches from main; pass
# `--base=@` to branch from HEAD instead. Extra flags go to `wt switch`. The
# `pre-start` hook in .config/wt.toml `direnv allow`s the new worktree.

# Fork a sibling worktree on a new branch.
[no-exit-message]
[positional-arguments]
fork SLUG *ARGS:
    wt switch --create --yes "$@"

# Run in the worktree. `--no-squash --no-commit` keeps each commit as written and
# refuses a dirty tree instead of committing it; the `pre-merge` hook in
# .config/wt.toml runs `just check` before the fast-forward, and `pre-remove`
# imports the gate records into this checkout. Extra flags go to `wt merge`.

# Gate, fast-forward the branch onto main and remove its worktree.
[no-exit-message]
[positional-arguments]
land *ARGS:
    wt merge --no-squash --no-commit --yes "$@"

# --- developer aids ----------------------------------------------------------

# A SHA of `unpinned` downloads once and prints the hash to record: for a
# vendor that blocks this host (Nordic answers Cloudflare 1009), so the wiring
# is in place and the first fetch from an allowed network pins it. Shared by
# the Android asset recipes and by `references`.

# Fetch a pinned artifact to DEST unless its sha256 already matches.
fetch URL DEST SHA:
    scripts/fetch.sh "{{ URL }}" "{{ DEST }}" "{{ SHA }}"

# Build the project.
build *args:
    cargo build --workspace -q {{ args }}

# Paths kept out of the coverage report, shared by both report passes below.
# main.rs is excluded — keep it thin; `just crap` excludes it too. The
# /registry/src/ ignore keeps local and CI reporting the same set when
# CARGO_HOME is relocated. A file-scope variable, not a shell one: `cover` has
# no shebang, so each of its lines runs in a fresh shell.
cover_ignore := 'src/main\.rs|/registry/src/'

# llvm-cov, unlike tarpaulin, merges the profraw of child processes, so
# subprocess-based CLI e2e tests actually attribute to the code they exercise.

# Run coverage with cargo-llvm-cov.
cover:
    scripts/cover.sh "{{ cover_ignore }}"

# Needs lcov from `just cover` first, and REFUSES a stale one rather than
# scoring it; see scripts/lcov-stale-reason.sh for why that refusal, not a
# dependency, is the right shape.

# Gate complex, undertested functions via the CRAP metric.
crap:
    scripts/crap.sh

# Is target/coverage/lcov.info usable against the tree in front of it? Empty
# output means yes; any other line names why not. Always exits 0: the reason,
# not the status, is the channel.

# Report why target/coverage/lcov.info is stale, or nothing when usable.
_lcov-stale-reason:
    scripts/lcov-stale-reason.sh

# Count tests across the workspace. `cargo nextest list` reads the suite
# without running it, so the count no longer depends on the runner's output
# format — the old `cargo test` scrape printed `0 tests` under nextest.
# Ignored tests are excluded, like nextest's own summary; a suite that fails
# to build still takes the recipe down under the global pipefail shell.

# Count tests across the workspace without running them.
count-tests:
    cargo nextest list --workspace --message-format json \
        | jq -r '[.["rust-suites"][].testcases[] | select(.ignored == false)] | "\(length) tests"'

# `awk NR<=20` and not `head -20`: head exits after its 20th line, which
# SIGPIPEs sort once the listing outgrows the pipe buffer, and pipefail would
# report that 141 as a recipe failure.

# Show top 20 files by line count.
file-sizes:
    find . -type f \( -name '*.rs' -o -name '*.md' \) ! -path './target/*' -exec wc -l {} + | sort -rn | awk 'NR <= 20'

# Deliberately NOT an arm of `just check`: a secret removed from the tree
# still lives in history, so a failing scan would block every commit until
# that history is rewritten. Run it once before publishing, and again after
# any history rewrite. `--redact` keeps findings off the terminal. Not
# memoized — history is not a file scope.

# Audit the whole git history for committed secrets.
secrets-history:
    gitleaks git . --log-opts=--all --no-banner --redact

# Dependency audit: advisories, license policy, and dependency bans, over both
# workspaces. Kept out of `just check` on purpose — it fetches the advisory
# database, so it needs network and has no business blocking an offline commit.
# CI runs it in its own job.
#
# `--hide-inclusion-graph` because the default prints the full inclusion tree
# for every crate it has anything to say about, and a `bans` warning prints one
# per duplicate version in the lock: 693 lines on this repo to say `advisories
# ok, bans ok, licenses ok`. The graph is what you want while chasing one
# finding — re-run without the flag then.

# Audit advisories, licenses and bans over both workspaces.
deny:
    cargo deny check --hide-inclusion-graph advisories licenses bans
    cd firmware && cargo deny check --hide-inclusion-graph advisories licenses bans

# Needs network, and is a dev aid rather than a gate: an upstream release is
# not a reason for CI to go red. Unrelated to `just outdatty-check`, which is
# about doc drift inside this repo, not dependency versions.

# List dependencies with newer versions available.
outdated:
    cargo outdated --workspace

# Fetch the official documents this repo cites into the gitignored
# `var/reference/`, pinned by URL and sha256 like the model payloads. The
# tracked `docs/references.md` is the index: what each file answers, where the
# claims that depend on it live, and the pins. Needs network, so it is not a
# `just check` arm. A hash mismatch means upstream changed: review the diff
# before bumping the pin.

# Fetch the cited reference documents into var/reference/.
references:
    scripts/fetch-references.sh

# Tag a release and push (usage: just release 0.1.0).
release VERSION:
    scripts/release.sh "{{ VERSION }}"

# Pre-PR mutation check — the daily driver. Sweeps only mutants touched by
# this branch's diff against main, so it needs no state file and covers new
# files for free (every line of a new file is "touched"). A surviving MISSED
# mutant is a real assertion gap: a line covered but not pinned.
#
# Parallelism defaults to 3 and is overridden from the environment
# (`CARGO_MUTANTS_JOBS=8 just mutants-diff`).

# Mutation-test only the lines this branch's diff touches.
[positional-arguments]
mutants-diff *ARGS:
    scripts/mutants-diff.sh "$@"

# Full-file mutation sweep — a dev aid, never a gate. Extra args pass through
# to cargo-mutants. File set and excludes come from .cargo/mutants.toml.

# Run a full-file mutation sweep.
mutants *ARGS:
    cargo mutants {{ ARGS }}
