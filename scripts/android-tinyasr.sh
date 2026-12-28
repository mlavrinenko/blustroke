#!/usr/bin/env bash
set -euo pipefail

src=$BLUSTROKE_ANDROID_VENDOR/tinyasr
cache=${BLUSTROKE_STATE:-android/.cache}/cache
bin=$cache/android-ndk-r27d/toolchains/llvm/prebuilt/linux-x86_64/bin
out=android/app/src/main/jniLibs
assets=android/app/build/native-notices
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

mkdir -p "$assets"
cp LICENSE-MIT "$assets/blustroke-LICENSE"
for library in sherpa-onnx onnxruntime; do
    install -m 644 "$BLUSTROKE_ANDROID_VENDOR/$library/LICENSE" "$assets/$library-LICENSE"
done
install -m 644 "$src/LICENSE" "$assets/TinyASR-LICENSE"
install -m 644 "$src/NOTICE" "$assets/TinyASR-NOTICE"

build() {
    local abi=$1 target=$2
    mkdir -p "$out/$abi"
    rustc --edition=2024 --crate-name=tinyasr --crate-type=staticlib --target "$target" \
        --cfg 'feature="std"' --cfg 'feature="c-api"' -O -Cpanic=abort \
        --remap-path-prefix="$src=tinyasr" \
        "$src/src/lib.rs" -o "$tmp/libtinyasr.a"
    "$bin/$target"29-clang -Wall -Werror -O2 -s -shared -fPIC -I "$src/include" \
        android/app/src/main/cpp/tinyasr_jni.c "$tmp/libtinyasr.a" \
        -Wl,--exclude-libs,ALL -Wl,--no-undefined -Wl,-z,max-page-size=16384 \
        -ldl -lm -llog -o "$out/$abi/libblustroke-tinyasr.so"
}

build arm64-v8a aarch64-linux-android
build x86_64 x86_64-linux-android
