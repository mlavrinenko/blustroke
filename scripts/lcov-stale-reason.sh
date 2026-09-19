#!/usr/bin/env bash
#
# Is target/coverage/lcov.info usable against the tree in front of it? Empty
# stdout means yes; any other line names why not. It ALWAYS exits 0 — the exit
# status is not the channel, so a caller that treats a reason as ordinary does
# not also get just's own `error: Recipe ... failed` line. One script rather
# than a copied `find`, because two staleness tests that could disagree are
# worse than none.
#
# The set is what `cover` measures plus what exercises it: `src` and `proto`
# are rendered, `tests` and `proto/tests` are the instrument, so a changed
# test moves the coverage of files it never edited.
#
# Why a refusal and not a `cover` dependency: that recipe is minutes of
# instrumented CPU and this gate is seconds, so someone iterating on one
# function's tests must be able to re-read the existing report. The refusal
# says the number would be a lie and leaves paying for a true one to the
# caller.
set -eo pipefail

lcov=target/coverage/lcov.info
if [ ! -f "$lcov" ]; then
    echo "$lcov is missing"
    exit 0
fi
newer=$(find src tests proto -name '*.rs' -newer "$lcov" -print -quit)
if [ -n "$newer" ]; then
    echo "$lcov predates $newer"
fi
