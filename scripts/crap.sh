#!/usr/bin/env bash
#
# `just crap` — gate complex, undertested functions via the CRAP metric. Needs
# lcov from `just cover` first, and REFUSES a stale one rather than scoring it
# (see scripts/lcov-stale-reason.sh). Threshold 30 is a sane greenfield
# default. `--exclude main.rs` is harmless for libs (where the file doesn't
# exist).
#
# `--workspace` walks each member crate's root recursively, so it also picks
# up the nested firmware workspace; that crate is `no_std` with no
# host-runnable tests, so it is excluded rather than scored as 0% covered.
# cargo-crap's default `--missing pessimistic` scores a function with NO
# coverage record as 0%, and test code has none: llvm-cov instruments what is
# under test, not the suite, so `tests/` and `proto/tests/` are excluded
# rather than grading test helpers.
#
# `--min 30` matched to `--threshold 30` is what makes a green run quiet: the
# table prints only what is at or above the cutoff, so there is nothing to say
# when nothing is wrong, and a red run still names every offender.
set -eo pipefail

reason=$(scripts/lcov-stale-reason.sh)
if [ -n "$reason" ]; then
    echo "just crap: $reason — run \`just cover\` first" >&2
    echo "  (a source the lcov never saw scores as 0% covered, not as unknown)" >&2
    exit 1
fi
cargo crap --lcov target/coverage/lcov.info --workspace \
    --exclude 'src/main.rs' --exclude 'firmware/**' \
    --exclude 'tests/**' --exclude 'proto/tests/**' --exclude '**/*_tests.rs' \
    --min 30 --threshold 30 --fail-above
