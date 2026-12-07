#!/usr/bin/env bash
# `just crap` — gate complex, undertested functions via the CRAP metric.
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
