#!/usr/bin/env bash
#
# `just android sherpa` — fetch and vendor the sherpa-onnx Android native
# libraries and Kotlin API. The `.so` files land in the gitignored app
# jniLibs; the Kotlin API sources are vendored under
# android/app/src/main/java/com/k2fsa/sherpa/onnx/ and compiled by AGP 9.4's
# built-in Kotlin (no separate AAR build — its Gradle module pins an older AGP
# and the Kotlin Gradle plugin we deliberately do not carry).
set -euo pipefail

url=$1
sha=$2
tag=$3
repo=$4

cache="${BLUSTROKE_STATE:-android/.cache}/cache"
tarball="$cache/$(basename "$url")"
scripts/fetch.sh "$url" "$tarball" "$sha"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
tar -xjf "$tarball" -C "$tmp" \
    ./jniLibs/arm64-v8a/libsherpa-onnx-jni.so \
    ./jniLibs/arm64-v8a/libsherpa-onnx-c-api.so \
    ./jniLibs/arm64-v8a/libsherpa-onnx-cxx-api.so \
    ./jniLibs/arm64-v8a/libonnxruntime.so
jni="android/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$jni"
cp -f "$tmp"/jniLibs/arm64-v8a/*.so "$jni"/
src="$cache/sherpa-onnx"
if [ ! -d "$src/.git" ]; then
    git -c advice.detachedHead=false clone --quiet --depth 1 --branch "$tag" "$repo" "$src"
fi
if ! git -C "$src" rev-parse -q --verify "refs/tags/$tag" >/dev/null; then
    git -C "$src" fetch --depth 1 origin tag "$tag"
fi
git -c advice.detachedHead=false -C "$src" checkout -q "$tag"
kapi="android/app/src/main/java/com/k2fsa/sherpa/onnx"
mkdir -p "$kapi" android/third_party/sherpa-onnx
cp -f "$src/sherpa-onnx/kotlin-api/"*.kt "$kapi"/
cp -f "$src/LICENSE" android/third_party/sherpa-onnx/LICENSE
echo "sherpa-onnx $tag: $(ls "$tmp"/jniLibs/arm64-v8a/*.so | wc -l) libs, $(ls "$kapi"/*.kt | wc -l) Kotlin files"
