#!/usr/bin/env bash
# Use the tagged tree, never the runner's working directory or signing material.
set -euo pipefail

name="blustroke-${1:?expected app version}"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git archive --prefix="$name/" HEAD | tar -x -C "$tmp"
tinyasr="$tmp/$name/android/third_party/tinyasr"
mkdir -p "$tinyasr"
tar -xf android/app/build/tinyasr.tar -C "$tinyasr" src include LICENSE
mkdir -p var/release
tar -czf "var/release/$name-source.tar.gz" -C "$tmp" "$name"
