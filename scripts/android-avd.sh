#!/usr/bin/env bash
#
# `just android avd` — create the x86_64 AVD the probes and the WAV runs use,
# in the shared state root, and print how to boot it. Idempotent: an existing
# AVD is left alone, so this is safe to run before every session.
#
# The AVD lives in $BLUSTROKE_STATE/android/avd, not in a worktree. An AVD
# inside a worktree dies with `just land`, and the emulator then keeps running
# from deleted files with no way to restart it.
set -euo pipefail

avd=blustroke-x86_64
image='system-images;android-35;google_apis;x86_64'
home=${ANDROID_AVD_HOME:?ANDROID_AVD_HOME is unset; the dev shell did not load (run: direnv allow)}

if [ -d "$home/$avd.avd" ]; then
    echo "AVD $avd already exists at $home/$avd.avd"
else
    mkdir -p "$home"
    # The system image ships no devices.xml, so avdmanager prints two Error
    # lines about it even when it succeeds; stream its output only on failure.
    if ! out=$(echo "" | avdmanager create avd --force --name "$avd" --package "$image" \
        --device pixel_6 --path "$home/$avd.avd" 2>&1); then
        printf '%s\n' "$out" >&2
        echo "android-avd: avdmanager could not create $avd" >&2
        exit 1
    fi
    echo "created AVD $avd at $home/$avd.avd"
fi

cat <<EOF

boot it with:
  \$ANDROID_HOME/emulator/emulator -avd $avd -no-window -no-audio \\
      -no-boot-anim -no-snapshot -gpu swiftshader_indirect -port 5554

The AVD has no microphone, so live RTF is unmeasurable there; the WAV probe's
decode RTF is the bound. Copy the x86_64 sherpa libraries in before building:
  tar xjf "\$BLUSTROKE_STATE/cache/sherpa-onnx-v2.0.3-android.tar.bz2" -C /tmp ./jniLibs/x86_64/
  cp /tmp/jniLibs/x86_64/*.so android/app/src/main/jniLibs/x86_64/
EOF
