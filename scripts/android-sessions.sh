#!/usr/bin/env bash
#
# `just android sessions` — list the sessions recorded in the app's private
# storage with their duration, the meta's sample count and the file's byte
# count, so a recording can be checked without pulling it off the device.
#
# The device must carry a debuggable build (`run-as`).
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

repo=$(git rev-parse --show-toplevel)
cd "$repo"

pkg=com.blustroke.app
root=files/sessions

ids=$(adb shell run-as "$pkg" ls "$root" 2>/dev/null | tr -d '\r' || true)
if [ -z "$ids" ]; then
    echo "no recorded sessions"
    exit 0
fi

printf '%-30s %9s %13s %12s\n' id seconds meta_samples audio_bytes
for id in $ids; do
    meta=$(adb shell run-as "$pkg" cat "$root/$id/meta.json" 2>/dev/null | tr -d '\r' || true)
    samples=$(printf '%s' "$meta" | sed -n 's/.*"samples": *\([0-9]*\).*/\1/p')
    rate=$(printf '%s' "$meta" | sed -n 's/.*"sampleRate": *\([0-9]*\).*/\1/p')
    bytes=$(adb shell run-as "$pkg" stat -c %s "$root/$id/audio.pcm" 2>/dev/null | tr -d '\r' || true)
    seconds=$(python3 -c "print(f'{${samples:-0} / ${rate:-16000}:.1f}')")
    printf '%-30s %9s %13s %12s\n' "$id" "$seconds" "${samples:-?}" "${bytes:-?}"
done
