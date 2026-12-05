#!/usr/bin/env bash
#
# `just android push-models` — push every fetched catalog model, one directory
# per id, and the generated WAV fixtures to the app's external files dir. The
# app loads models from getExternalFilesDir(null)/models/<id> and picks
# `sample-<tag>.wav` for the active profile's language, so every fixture is
# pushed under its own name.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

models_root=$1
dest=/sdcard/Android/data/com.blustroke.app/files
adb shell mkdir -p "$dest/models"
shopt -s nullglob
for dir in "$models_root"/*/; do
    id="$(basename "$dir")"
    adb shell mkdir -p "$dest/models/$id"
    adb push "$dir." "$dest/models/$id/"
done
samples=(android/models/sample*.wav)
if [ ${#samples[@]} -gt 0 ]; then
    adb push "${samples[@]}" "$dest/"
fi
# `adb shell mkdir` creates as shell:ext_data_rw mode 2770, and the app is
# neither the owner nor in that group, so it cannot traverse the directories
# and every model reads as missing. The pushed files are 0664 and already
# readable; only the directories need the other bits.
adb shell chmod -R 777 "$dest/models"
adb shell ls -l "$dest"
