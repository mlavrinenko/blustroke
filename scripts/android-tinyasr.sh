#!/usr/bin/env bash
# The upstream repository includes over a gigabyte of model weights. Fetch
# only the code, headers and license; the catalog owns all weight downloads.
set -euo pipefail

rev=39021c5372df3d311c9968583c60331e03ab097b
cache=${BLUSTROKE_STATE:-android/.cache}/cache
bin=$cache/android-ndk-r27d/toolchains/llvm/prebuilt/linux-x86_64/bin
repo=$cache/tinyasr.git
out=android/app/src/main/jniLibs
assets=android/app/build/native-notices
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

fetch_source() {
    if [ ! -d "$repo" ]; then
        git init --bare -q "$repo"
        git -C "$repo" remote add origin https://github.com/dkaraush/tinyasr.git
    fi
    if ! git -C "$repo" show-ref --verify --quiet "refs/ready/$rev"; then
        git -C "$repo" fetch --quiet --filter=blob:none --no-tags --depth=1 origin "$rev"
        git -C "$repo" ls-tree -r "$rev" src include LICENSE | awk '{print $3}' |
            git -C "$repo" fetch --quiet --filter=blob:none --no-tags --stdin origin
        git -C "$repo" update-ref "refs/ready/$rev" "$rev"
    fi
    for dir in src include; do
        git --no-lazy-fetch -C "$repo" archive --prefix="$dir/" "$rev:$dir" | tar -x -C "$tmp"
    done
    git --no-lazy-fetch -C "$repo" cat-file blob "$rev:LICENSE" >"$tmp/LICENSE"
}

# A release source archive already contains the inputs to rustc and clang.
bundled=android/third_party/tinyasr
if [ -d "$bundled" ]; then
    cp -R "$bundled"/{src,include,LICENSE} "$tmp/"
else
    fetch_source
fi
mkdir -p "$assets"
tar -cf android/app/build/tinyasr.tar -C "$tmp" src include LICENSE
cp LICENSE-MIT "$assets/blustroke-LICENSE"
for library in sherpa-onnx onnxruntime; do
    cp "android/third_party/$library/LICENSE" "$assets/$library-LICENSE"
done
cp "$tmp/LICENSE" "$assets/TinyASR-LICENSE"
printf 'Blustroke Android and TinyASR: GPL-3.0-or-later\nhttps://github.com/dkaraush/tinyasr/tree/%s\n' "$rev" >"$assets/TinyASR-NOTICE"

build() {
    local abi=$1 target=$2
    mkdir -p "$out/$abi"
    rustc --edition=2024 --crate-name=tinyasr --crate-type=staticlib --target "$target" \
        --cfg 'feature="std"' --cfg 'feature="c-api"' -O -Cpanic=abort \
        --remap-path-prefix="$tmp=tinyasr" \
        "$tmp/src/lib.rs" -o "$tmp/libtinyasr.a"
    "$bin/$target"29-clang -Wall -Werror -O2 -s -shared -fPIC -I "$tmp/include" \
        android/app/src/main/cpp/tinyasr_jni.c "$tmp/libtinyasr.a" \
        -Wl,--exclude-libs,ALL -Wl,--no-undefined -Wl,-z,max-page-size=16384 \
        -ldl -lm -llog -o "$out/$abi/libblustroke-tinyasr.so"
}

build arm64-v8a aarch64-linux-android
build x86_64 x86_64-linux-android
