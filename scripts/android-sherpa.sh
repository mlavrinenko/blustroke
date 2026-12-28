#!/usr/bin/env bash
# `just android sherpa` — fetch and vendor the sherpa-onnx Android native
# libraries and Kotlin API.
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
tar -xjf "$tarball" -C "$tmp" ./jniLibs/arm64-v8a/ ./jniLibs/x86_64/
for abi in arm64-v8a x86_64; do
    jni="android/app/src/main/jniLibs/$abi"
    mkdir -p "$jni"
    cp -f "$tmp/jniLibs/$abi/"*.so "$jni"/
done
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
echo "sherpa-onnx $tag: $(ls "$tmp"/jniLibs/*/*.so | wc -l) libs, $(ls "$kapi"/*.kt | wc -l) Kotlin files"
