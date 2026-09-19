#!/usr/bin/env bash
#
# `just cover` — run coverage with cargo-llvm-cov. llvm-cov, unlike tarpaulin,
# merges the profraw of child processes, so subprocess-based CLI e2e tests
# actually attribute to the code they exercise. Instrument once (--no-report),
# then render both reports from that profdata. Both reports pass `--workspace`:
# without it the report side defaults to the root package and silently drops
# every other member (proto today).
set -euo pipefail

ignore=$1

mkdir -p target/coverage
# Drop an earlier run's profraw before instrumenting: --no-report only
# accumulates, so a removed binary's profile would merge into this report.
cargo llvm-cov clean --workspace
# The same runner `just test` gates on. Process-per-test and shared-process
# are different execution models, and a suite that passes under one can fail
# under the other with nothing saying so.
cargo llvm-cov nextest --workspace --no-report
cargo llvm-cov report --workspace --ignore-filename-regex "$ignore" \
    --lcov --output-path target/coverage/lcov.info
cargo llvm-cov report --workspace --ignore-filename-regex "$ignore" --fail-under-lines 70
