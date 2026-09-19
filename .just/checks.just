# The gate set behind `just check` and the mmz plumbing that memoizes it.
# Each arm runs as `just mmz <subgate>`: mmz wraps it, so a no-op re-run skips
# every arm whose declared inputs are unchanged, and the pre-commit hook's
# `mmz --is-fresh --tag gate` asserts they all passed without running any.
# Per-rule scopes and the `gate` tag live in .mmz/config.yaml. The shell is
# one default shell, so every arm starts there.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Run all checks in parallel (fmt + clippy + tests + unused deps + Kotlin lint
# + Kotlin compile + file size + drift + copy-paste + privacy + secrets, each
# also for the separate firmware workspace).
[parallel]
check: (mmz "fmt-check") (mmz "clippy") (mmz "test") (mmz "machete") \
       (mmz "lint-kotlin") (mmz "android-compile") (mmz "check-file-size") \
       (mmz "check-dry") (mmz "privacy-check") (mmz "secrets-check") \
       (mmz "outdatty-check") (mmz "layouts-check") (mmz "firmware-fmt") \
       (mmz "firmware-clippy") (mmz "firmware-machete")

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
[no-exit-message]
mmz *ARGS:
    mmz just {{ ARGS }}

# Show each memoized rule's freshness — i.e. which arms of `just check` would
# actually re-run, and whether the pre-commit hook's `mmz --is-fresh --tag
# gate` would pass right now. Reads mmz's records; runs no gate.
status:
    mmz --status

# Fail if a source changed without its dependents being re-confirmed.
outdatty-check:
    outdatty check

# Re-confirm dependency groups: record current hashes into outdatty.lock.
outdatty-update:
    outdatty update

# Regenerate the app's layout asset from pinned xkb data. Adding a layout is a
# row in scripts/layouts.tsv, never a Kotlin or Rust table.
layouts:
    python3 scripts/generate-layouts.py

# Fail when the committed asset no longer matches the generator's output, so a
# hand-edit or a stale asset cannot ride a cached pass.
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
[positional-arguments]
test *ARGS:
    cargo nextest run --workspace --status-level fail "$@"

# Run clippy only.
clippy:
    cargo clippy --workspace --all-targets -q -- -D warnings

# Auto-fix clippy warnings (allow-dirty/-staged: fix-check runs pre-commit, tree is dirty).
clippy-fix:
    cargo clippy --fix --workspace --all-targets --allow-dirty --allow-staged -- -D warnings
    cd firmware && cargo clippy --fix --allow-dirty --allow-staged -- -D warnings

# Format code.
fmt:
    cargo fmt --all
    cd firmware && cargo fmt --all

# Format check (CI-friendly).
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
eject PCT='90':
    paths="$(linecop --baseline {{ PCT }} --format paths || true)"
    printf '%s\n' "$paths" | awk '/^\.\/src\/.*\.rs$/' | ejectest apply src --files-from - --lenient

# Check for oversized files (fails if any exceed limits).
check-file-size:
    linecop

# Copy-paste gate: fail on any duplicated Rust block across the workspace.
# jscpd (the Rust port, packaged via qahq in flake.nix) fails on any duplicated
# block of >=70 tokens, naming both spans. Fix a finding by extracting a shared
# helper — never by shuffling tokens until the detector loses the scent.
#
# `--exit-code 1` is spelled with its value: bare `--exit-code` would swallow
# the following path argument as its optional code.
check-dry:
    jscpd --no-tips -k 70 -f rust --exit-code 1 src tests proto/src

# Privacy gate: fail on a tracked recording or a tracked text file carrying a
# live Bluetooth address, ADB/USB serial, or Nordic device id. The scan and its
# allowlist of obvious synthetic values live in scripts/privacy-check.sh; the
# policy it enforces is in AGENTS.md.
privacy-check:
    scripts/privacy-check.sh

# Secret gate: gitleaks with its default ruleset over the working tree (tracked
# plus untracked-but-not-ignored), so a key is caught as it is written rather
# than only once it reaches history. Gitleaks is local (regex + entropy, no
# network, no telemetry); the mirroring that keeps it off build output lives in
# scripts/secrets-check.sh. An arm of `just check`.
secrets-check:
    scripts/secrets-check.sh

# Point git at the tracked pre-commit hook (`.githooks/pre-commit` asserts
# `mmz --is-fresh --tag gate` against the worktree, running nothing of its
# own). The dev shell runs this recipe from shellHook on entry, so a fresh
# clone's first `nix develop` wires the hook and edits to the tracked file
# take effect live (no copy to refresh). Bypass a single commit with
# `git commit --no-verify`.
install-hooks:
    git config core.hooksPath .githooks
    rm -f .git/hooks/pre-commit
    chmod +x .githooks/pre-commit
    echo "installed .githooks"
