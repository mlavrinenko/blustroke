set quiet

# `-e` aborts a line at its first failure and `-o pipefail` counts a failure
# anywhere in a pipeline; just's default `sh -cu` does neither. No `-u`: recipe
# bodies interpolate `{{ }}` and read optional env overrides.
set shell := ["bash", "-eo", "pipefail", "-c"]

# Keep `#` lines inside a recipe in the justfile instead of handing each to a
# throwaway shell.
set ignore-comments

# The project-wide CLI: the gate set and its memoization, the formatters, the
# coverage and release aids. Domain recipes live in `.just/` as subcommands;
# any shell body longer than five lines lives in `scripts/`.

[doc("Build, lint and install the Android app, and fetch the pinned STT payloads it runs on.")]
mod android '.just/android.just'
[doc("Drive the attached phone over adb.")]
mod device '.just/device.just'
[doc("Type through the dongle and diagnose its Bluetooth link.")]
mod dongle '.just/dongle.just'
[doc("Build, flash and diagnose the nRF52840 firmware workspace.")]
mod fw '.just/firmware.just'

[doc("List every recipe, `.just/` modules included.")]
default:
    @just --list --list-submodules

# --- environment -------------------------------------------------------------

[doc("Check the shared state root, the keystore, the AVD and the attached device.")]
doctor:
    scripts/android-doctor.sh

# --- gate set ----------------------------------------------------------------

[doc("Run fixes, then all checks.")]
fix-check: eject clippy-fix fmt check

[doc("Run all checks in parallel.")]
[parallel]
check: (mmz "fmt-check") (mmz "clippy") (mmz "test") (mmz "machete") (mmz "android lint") (mmz "android compile") (mmz "android labels-check") (mmz "check-file-size") (mmz "check-inputs") (mmz "check-dry") (mmz "privacy-check") (mmz "secrets-check") (mmz "outdatty-check") (mmz "layouts-check") (mmz "fw fmt") (mmz "fw clippy") (mmz "fw machete")

[doc("Run a just recipe through mmz's memoization.")]
[no-exit-message]
mmz *ARGS:
    mmz just {{ ARGS }}

[doc("Show each memoized rule's freshness.")]
status:
    mmz --status

[doc("Fail if a source changed without its dependents being re-confirmed.")]
outdatty-check:
    outdatty check

[doc("Re-confirm dependency groups: record current hashes into outdatty.lock.")]
outdatty-update:
    outdatty update

[doc("Regenerate the app's layout asset from pinned xkb data.")]
layouts:
    python3 scripts/generate-layouts.py

[doc("Fail on a stale generated layout asset.")]
layouts-check:
    python3 scripts/generate-layouts.py --check

# `cargo llvm-cov nextest` ignores the profile's status level, so the flag stays.
[doc("Run the workspace test suite through nextest.")]
[positional-arguments]
test *ARGS:
    cargo nextest run --workspace --status-level fail "$@"

[doc("Run clippy only.")]
clippy:
    cargo clippy --workspace --all-targets -q -- -D warnings

[doc("Auto-fix clippy warnings.")]
clippy-fix:
    cargo clippy --fix --workspace --all-targets --allow-dirty --allow-staged -- -D warnings
    cd firmware && cargo clippy --fix --allow-dirty --allow-staged -- -D warnings

[doc("Format every file.")]
fmt: android::fmt
    cargo fmt --all
    cd firmware && cargo fmt --all
    just --fmt

[doc("Check that Rust and the Justfile are formatted (Kotlin: `android lint`).")]
fmt-check:
    cargo fmt --all -- --check
    cd firmware && cargo fmt --all -- --check
    just --fmt --check

[doc("Check for unused dependencies.")]
machete:
    cargo machete

# linecop exits 1 whenever the baseline finds anything; filter its paths.
[doc("Eject inline tests from Rust files nearing the linecop limit.")]
eject PCT='90':
    paths="$(linecop --baseline {{ PCT }} --format paths || true)"
    printf '%s\n' "$paths" | awk '/^\.\/src\/.*\.rs$/' | ejectest apply src --files-from - --lenient

[doc("Check for oversized files (fails if any exceed limits).")]
check-file-size:
    linecop

[doc("Fail if an mmz scope glob resolves to nothing.")]
check-inputs:
    scripts/check-inputs.sh

[doc("Fail on duplicated Rust and Kotlin code blocks across the workspace.")]
[parallel]
check-dry: check-dry-rust check-dry-app

[doc("Fail on duplicated Rust code blocks across both Rust trees (>=60 tokens).")]
check-dry-rust:
    jscpd --no-tips -k 60 -f rust --exit-code 1 -r xcode src tests proto/src firmware/src

# Imports repeat up to ~130 tokens and cannot be deduplicated, so they are excluded.
[doc("Fail on duplicated Kotlin code blocks (>=60 tokens, imports ignored).")]
check-dry-app:
    jscpd --no-tips --skip-comments -k 60 -f kotlin --exit-code 1 -r xcode \
        --ignore-pattern '(?m)^\s*import\b.*$' \
        -i '**/com/k2fsa/sherpa/onnx/**' -i '**/build/**' \
        android/app/src/main/java android/app/src/test/java \
        android/proto/src/main/kotlin android/proto/src/test/kotlin \
        android/moonshine/src/main/java

[doc("Fail on a tracked recording or live device identifier.")]
privacy-check:
    scripts/privacy-check.sh

[doc("Scan the working tree for secrets with gitleaks.")]
secrets-check:
    scripts/secrets-check.sh

[doc("Point git at the tracked pre-commit hook.")]
install-hooks:
    git config core.hooksPath .githooks
    rm -f .git/hooks/pre-commit
    chmod +x .githooks/pre-commit
    echo "installed .githooks"

[doc("Fork a sibling worktree on a new branch.")]
[no-exit-message]
[positional-arguments]
fork SLUG *ARGS:
    wt switch --create --yes "$@"

[doc("Gate, fast-forward the branch onto main and remove its worktree.")]
[no-exit-message]
[positional-arguments]
land *ARGS:
    wt merge --no-squash --no-commit --yes "$@"

# --- developer aids ----------------------------------------------------------

# A SHA of `unpinned` downloads once and prints the hash to record.
[doc("Fetch a pinned artifact to DEST unless its sha256 already matches.")]
fetch URL DEST SHA:
    scripts/fetch.sh "{{ URL }}" "{{ DEST }}" "{{ SHA }}"

[doc("Build the project.")]
build *args:
    cargo build --workspace -q {{ args }}

# Paths kept out of the coverage report, shared by both report passes below.
cover_ignore := 'src/main\.rs|/registry/src/'

[doc("Run coverage with cargo-llvm-cov.")]
cover:
    scripts/cover.sh "{{ cover_ignore }}"

[doc("Gate complex, undertested functions via the CRAP metric.")]
crap:
    scripts/crap.sh

[doc("Report why target/coverage/lcov.info is stale, or nothing when usable.")]
_lcov-stale-reason:
    scripts/lcov-stale-reason.sh

[doc("Count tests across the workspace without running them.")]
count-tests:
    cargo nextest list --workspace --message-format json \
        | jq -r '[.["rust-suites"][].testcases[] | select(.ignored == false)] | "\(length) tests"'

# `awk NR<=20` and not `head -20`: head SIGPIPEs sort once the listing outgrows the pipe buffer.
[doc("Show top 20 files by line count.")]
file-sizes:
    find . -type f \( -name '*.rs' -o -name '*.md' \) ! -path './target/*' -exec wc -l {} + | sort -rn | awk 'NR <= 20'

[doc("Audit the whole git history for committed secrets.")]
secrets-history:
    gitleaks git . --log-opts=--all --no-banner --redact

# `--hide-inclusion-graph` keeps a clean run to one line per workspace.
[doc("Audit advisories, licenses and bans over both workspaces.")]
deny:
    cargo deny check --hide-inclusion-graph advisories licenses bans
    cd firmware && cargo deny check --hide-inclusion-graph advisories licenses bans

[doc("List dependencies with newer versions available.")]
outdated:
    cargo outdated --workspace

[doc("Fetch the cited reference documents into var/reference/.")]
references:
    scripts/fetch-references.sh

[doc("Tag a release and push (usage: just release 0.1.0).")]
release VERSION:
    scripts/release.sh "{{ VERSION }}"

[doc("Mutation-test only the lines this branch's diff touches.")]
[positional-arguments]
mutants-diff *ARGS:
    scripts/mutants-diff.sh "$@"

[doc("Run a full-file mutation sweep.")]
mutants *ARGS:
    cargo mutants {{ ARGS }}
