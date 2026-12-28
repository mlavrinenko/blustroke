#!/usr/bin/env bash
# Use the tagged tree, never the runner's working directory or signing material.
set -euo pipefail

name="blustroke-${1:?expected app version}"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
git archive --prefix="$name/" HEAD | tar -x -C "$tmp"
cp -R --no-preserve=mode "$BLUSTROKE_ANDROID_VENDOR"/{sherpa-onnx,onnxruntime,tinyasr} \
    "$tmp/$name/android/third_party/"
mkdir -p var/release
tar -czf "var/release/$name-source.tar.gz" -C "$tmp" "$name"
