#!/usr/bin/env bash
# `just android separator-native` — build the separator JNI shim with the
# pinned NDK against the app's own onnxruntime, into the gitignored jniLibs.
set -euo pipefail

repo=$(git rev-parse --show-toplevel)
cd "$repo"

url=$1
sha=$2

jni=android/app/src/main/jniLibs/arm64-v8a
ort=$jni/libonnxruntime.so
if [ ! -f "$ort" ]; then
    echo "separator-native: missing $ort; run \`just android sherpa\` first" >&2
    exit 1
fi

cache=${BLUSTROKE_STATE:-android/.cache}/cache
zip="$cache/$(basename "$url")"
scripts/fetch.sh "$url" "$zip" "$sha"

ndk="$cache/android-ndk-r27d"
cc="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
if [ ! -x "$cc" ]; then
    echo "extracting $(basename "$url") (one-time, ~2.9 GB) ..." >&2
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT
    # unzip restores the NDK's symlinks and the executable bits; python3's
    # zipfile -e does neither.
    unzip -q "$zip" -d "$tmp"
    rm -rf "$ndk"
    mv "$tmp/android-ndk-r27d" "$ndk"
fi

"$cc" -O2 -s -shared -fPIC \
    -I android/third_party/onnxruntime/include \
    -o "$jni/libblustroke-separator.so" \
    android/app/src/main/cpp/separator_jni.c \
    -L "$jni" -lonnxruntime -Wl,-rpath-link,"$jni" -llog
echo "separator-native: $jni/libblustroke-separator.so ($(stat -c %s "$jni/libblustroke-separator.so") bytes)"
