#!/usr/bin/env bash
set -euo pipefail

jni=android/app/src/main/jniLibs
mkdir -p "$jni"
tar -xjf "$BLUSTROKE_SHERPA_ANDROID" -C "$jni" --strip-components=2 --wildcards \
    './jniLibs/arm64-v8a/*.so' './jniLibs/x86_64/*.so'
