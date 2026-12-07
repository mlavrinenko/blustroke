#!/usr/bin/env bash
# Is target/coverage/lcov.info usable against the tree in front of it?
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
