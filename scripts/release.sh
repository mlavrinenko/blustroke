#!/usr/bin/env bash
#
# `just release VERSION` — tag a release and push. The version must already be
# in Cargo.toml, and every gate must be fresh, so a release cannot ride a red
# tree.
set -eo pipefail

version=$1

cargo_version=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
if [ "$version" != "$cargo_version" ]; then
    echo "error: requested v$version but Cargo.toml is $cargo_version; bump Cargo.toml first" >&2
    exit 1
fi
mmz --is-fresh --tag gate
git tag -a "v$version" -m "v$version"
git push origin "v$version"
