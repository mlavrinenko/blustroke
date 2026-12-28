#!/usr/bin/env bash
# Sign only the release variant, outside Gradle. The PKCS#12 store has one key.
set -euo pipefail

version=${1:?expected app version}
tools="$ANDROID_HOME/build-tools/36.0.0"
apk=android/app/build/outputs/apk/release/app-release-unsigned.apk
badging=$("$tools/aapt" dump badging "$apk")
if [[ $badging != *"versionName='$version'"* || $badging == *application-debuggable* ]]; then
    echo "Expected a non-debuggable APK for version $version" >&2
    exit 1
fi

: "${ANDROID_KEYSTORE_BASE64:?missing Android release keystore}"
: "${ANDROID_KEYSTORE_PASSWORD:?missing Android release password}"
key=$(mktemp)
trap 'rm -f "$key"' EXIT
printf '%s' "$ANDROID_KEYSTORE_BASE64" | base64 --decode > "$key"
mkdir -p var/release
signed="var/release/blustroke-$version.apk"
"$tools/apksigner" sign --ks "$key" --ks-pass env:ANDROID_KEYSTORE_PASSWORD --out "$signed" "$apk"
"$tools/apksigner" verify --print-certs "$signed"
