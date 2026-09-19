# Developer aids that are not gate arms: coverage, dependency audits, the
# reference fetch, mutation testing and the release tag.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Build the project.
build *args:
    cargo build --workspace -q {{ args }}

# Paths kept out of the coverage report, shared by both report passes below.
# main.rs is excluded — keep it thin; `just crap` excludes it too. The
# /registry/src/ ignore keeps local and CI reporting the same set when
# CARGO_HOME is relocated. A file-scope variable, not a shell one: `cover` has
# no shebang, so each of its lines runs in a fresh shell.
cover_ignore := 'src/main\.rs|/registry/src/'

# Run coverage with cargo-llvm-cov. llvm-cov, unlike tarpaulin, merges the
# profraw of child processes, so subprocess-based CLI e2e tests actually
# attribute to the code they exercise.
cover:
    scripts/cover.sh "{{ cover_ignore }}"

# Gate complex, undertested functions via the CRAP metric. Needs lcov from
# `just cover` first, and REFUSES a stale one rather than scoring it; see
# scripts/lcov-stale-reason.sh for why that refusal, not a dependency, is the
# right shape.
crap:
    scripts/crap.sh

# Is target/coverage/lcov.info usable against the tree in front of it? Empty
# output means yes; any other line names why not. Always exits 0: the reason,
# not the status, is the channel.
lcov-stale-reason:
    scripts/lcov-stale-reason.sh

# Count tests across the workspace. `cargo nextest list` reads the suite
# without running it, so the count no longer depends on the runner's output
# format — the old `cargo test` scrape printed `0 tests` under nextest.
# Ignored tests are excluded, like nextest's own summary; a suite that fails
# to build still takes the recipe down under the global pipefail shell.
count-tests:
    cargo nextest list --workspace --message-format json \
        | jq -r '[.["rust-suites"][].testcases[] | select(.ignored == false)] | "\(length) tests"'

# Show top 20 files by line count. `awk NR<=20` and not `head -20`: head exits
# after its 20th line, which SIGPIPEs sort once the listing outgrows the pipe
# buffer, and pipefail would report that 141 as a recipe failure.
file-sizes:
    find . -type f \( -name '*.rs' -o -name '*.md' \) ! -path './target/*' -exec wc -l {} + | sort -rn | awk 'NR <= 20'

# Audit the whole git history for committed secrets. Deliberately NOT an arm of
# `just check`: a secret removed from the tree still lives in history, so a
# failing scan would block every commit until that history is rewritten. Run it
# once before publishing, and again after any history rewrite. `--redact` keeps
# findings off the terminal. Not memoized — history is not a file scope.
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
deny:
    cargo deny check --hide-inclusion-graph advisories licenses bans
    cd firmware && cargo deny check --hide-inclusion-graph advisories licenses bans

# List dependencies with newer versions available. Needs network, and is a dev
# aid rather than a gate: an upstream release is not a reason for CI to go red.
# Unrelated to `just outdatty-check`, which is about doc drift inside this repo,
# not dependency versions.
outdated:
    cargo outdated --workspace

# Fetch the official documents this repo cites into the gitignored
# `var/reference/`, pinned by URL and sha256 like the model payloads. The
# tracked `docs/references.md` is the index: what each file answers, where the
# claims that depend on it live, and the pins. Needs network, so it is not a
# `just check` arm. A hash mismatch means upstream changed: review the diff
# before bumping the pin.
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
[positional-arguments]
mutants-diff *ARGS:
    scripts/mutants-diff.sh "$@"

# Full-file mutation sweep — a dev aid, never a gate. Extra args pass through
# to cargo-mutants. File set and excludes come from .cargo/mutants.toml.
mutants *ARGS:
    cargo mutants {{ ARGS }}
