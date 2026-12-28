#!/usr/bin/env bash
# `just android screens-readme`: copy the README screenshots out of var/screens/.
set -euo pipefail

repo=$(git rev-parse --show-toplevel)
cd "$repo"

src=var/screens
dest=docs/screens
shots=(dictate-dark sessions models settings)

mkdir -p "$dest"
for name in "${shots[@]}"; do
    png="$src/$name.png"
    if [ ! -f "$png" ]; then
        echo "android-screens-readme: $png is missing; run \`just android screens\` first" >&2
        exit 1
    fi
    if [ "$(od -An -N4 -tx1 "$png" | tr -d ' \n')" != 89504e47 ]; then
        echo "android-screens-readme: $png is not a PNG" >&2
        exit 1
    fi
    target="$dest/${name%-dark}.png"
    cp "$png" "$target"
    echo "wrote $target"
done
