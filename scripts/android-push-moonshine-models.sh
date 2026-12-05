#!/usr/bin/env bash
#
# `just android push-moonshine-models` — push the Moonshine model and sample
# WAV to the moonshine app's external files dir. Same contract as
# `just android push-models`, different applicationId; the Moonshine probe app
# knows only the English `sample.wav`.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

moonshine_dir=$1
dest=/sdcard/Android/data/com.blustroke.moonshine/files
adb shell mkdir -p "$dest"
adb push "$moonshine_dir/." "$dest/"
if [ -f android/models/sample.wav ]; then
    adb push android/models/sample.wav "$dest/sample.wav"
fi
adb shell ls -l "$dest"
