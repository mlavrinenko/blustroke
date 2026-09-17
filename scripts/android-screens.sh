#!/usr/bin/env bash
#
# `just android-screens`: boot a headless x86_64 AVD, install the debug APK,
# walk the three bottom-bar destinations and capture one PNG each into
# var/screens/. Review evidence, not a gate: it needs /dev/kvm and the first
# run pays for the AVD.
#
# All emulator state stays inside the checkout's gitignored var/: the AVD under
# var/android, the PNGs and the emulator log under var/screens. The SDK calls
# below use the emulator SDK (ANDROID_EMULATOR_HOME, flake.nix), which carries
# the system image; the app's compile SDK is not involved after the build.
# The emulator gets its own port and the script refuses to touch another one.

set -euo pipefail

repo=$(git rev-parse --show-toplevel)
cd "$repo"

: "${ANDROID_EMULATOR_HOME:?run through \`just android-screens\` in the dev shell}"

apk=android/app/build/outputs/apk/debug/app-debug.apk
pkg=com.blustroke.app
out=var/screens
avd=blustroke-x86_64
image='system-images;android-35;google_apis;x86_64'
port=5554
serial=emulator-$port

[ -f "$apk" ] || {
    echo "android-screens: $apk is missing; run \`just android-build\` first" >&2
    exit 1
}
if adb devices | grep -q "^$serial[[:space:]]"; then
    echo "android-screens: $serial is already in use; stop that emulator first" >&2
    exit 1
fi

# Project-local AVD home, so the emulator never reads or writes ~/.android or
# the Gradle-owned android/.android.
export ANDROID_USER_HOME="$repo/var/android"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
export ANDROID_HOME="$ANDROID_EMULATOR_HOME"
export ANDROID_SDK_ROOT="$ANDROID_EMULATOR_HOME"
mkdir -p "$out" "$ANDROID_AVD_HOME"

tmpdir=$(mktemp -d)
emu_pid=
# Leave nothing behind: shut the emulator down (gracefully first, then by
# signal) and drop the scratch dump on every exit, success or failure.
cleanup() {
    local status=$?
    if [ -n "$emu_pid" ]; then
        adb -s "$serial" emu kill >/dev/null 2>&1 || true
        for _ in $(seq 1 20); do
            kill -0 "$emu_pid" 2>/dev/null || break
            sleep 0.5
        done
        kill "$emu_pid" >/dev/null 2>&1 || true
    fi
    rm -rf "$tmpdir"
    return "$status"
}
trap cleanup EXIT

# Parse the uiautomator hierarchy for a node whose text or content description
# is exactly WANT and print its centre as "x y". When several nodes share the
# label (a screen title above the bottom bar), the lowest one wins — that is
# the bar. Prints nothing and fails when the node is absent.
tap_text() {
    local want=$1 tries=${2:-10} center x y
    for _ in $(seq 1 "$tries"); do
        adb -s "$serial" shell uiautomator dump /data/local/tmp/window.xml >/dev/null 2>&1 || true
        adb -s "$serial" exec-out cat /data/local/tmp/window.xml >"$tmpdir/window.xml" 2>/dev/null || true
        center=$(python3 - "$want" "$tmpdir/window.xml" <<'PY' || true
import re
import sys
import xml.etree.ElementTree as ET

want, path = sys.argv[1], sys.argv[2]
try:
    root = ET.parse(path).getroot()
except (ET.ParseError, OSError):
    sys.exit(1)
bounds = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
hits = []
for node in root.iter("node"):
    if want not in (node.get("text", ""), node.get("content-desc", "")):
        continue
    match = bounds.match(node.get("bounds", ""))
    if match:
        x1, y1, x2, y2 = (int(part) for part in match.groups())
        hits.append(((y1 + y2) // 2, (x1 + x2) // 2))
if not hits:
    sys.exit(1)
y, x = max(hits)
print(x, y)
PY
)
        if [ -n "$center" ]; then
            read -r x y <<<"$center"
            adb -s "$serial" shell input tap "$x" "$y"
            return 0
        fi
        sleep 1
    done
    return 1
}

# Capture the screen to var/screens/<name>.png and refuse a non-PNG.
shot() {
    local name=$1
    adb -s "$serial" exec-out screencap -p >"$out/$name.png"
    if [ "$(od -An -N4 -tx1 "$out/$name.png" | tr -d ' \n')" != 89504e47 ]; then
        echo "android-screens: $out/$name.png is not a PNG; see $out/emulator.log" >&2
        exit 1
    fi
    echo "captured $out/$name.png"
}

# The AVD is created once and reused; deleting var/android rebuilds it. pixel_6
# pins a 1080x2400 screen, so a screenshot is comparable across runs.
if ! "$ANDROID_HOME/emulator/emulator" -list-avds | grep -qx "$avd"; then
    echo "creating AVD $avd ($image)"
    # The system image ships no devices.xml, so avdmanager prints two Error
    # lines about it even when it succeeds; stream its output only on failure.
    if ! create_out=$(echo "" | avdmanager create avd --force --name "$avd" --package "$image" \
        --device pixel_6 --path "$ANDROID_AVD_HOME/$avd.avd" 2>&1); then
        printf '%s\n' "$create_out" >&2
        echo "android-screens: avdmanager could not create $avd" >&2
        exit 1
    fi
fi

adb start-server >/dev/null
echo "booting $avd on $serial (log: $out/emulator.log)"
"$ANDROID_HOME/emulator/emulator" -avd "$avd" \
    -no-window -no-audio -no-boot-anim -no-snapshot \
    -gpu swiftshader_indirect -port "$port" \
    >"$out/emulator.log" 2>&1 </dev/null &
emu_pid=$!

timeout 300 adb -s "$serial" wait-for-device || {
    echo "android-screens: $serial did not come up; see $out/emulator.log" >&2
    exit 1
}
booted=
for _ in $(seq 1 180); do
    booted=$(adb -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$booted" = 1 ] && break
    kill -0 "$emu_pid" 2>/dev/null || {
        echo "android-screens: the emulator died during boot" >&2
        tail -n 20 "$out/emulator.log" >&2 || true
        exit 1
    }
    sleep 2
done
[ "$booted" = 1 ] || {
    echo "android-screens: $avd never reached sys.boot_completed" >&2
    exit 1
}
adb -s "$serial" shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
adb -s "$serial" shell wm dismiss-keyguard >/dev/null 2>&1 || true

# A fresh install per run: `pm clear` drops the app's data, so the first-run
# pairing overlay is always exercised and the Models screen always shows the
# catalog download state rather than whatever a previous run left behind.
adb -s "$serial" install -r "$apk"
adb -s "$serial" shell pm clear "$pkg" >/dev/null
adb -s "$serial" shell am start -W -n "$pkg/.MainActivity" >/dev/null
sleep 3

# The overlay covers the bar on first launch; it is not there on a re-run
# without pm clear, so absence is fine.
if tap_text "Skip for now" 5; then
    sleep 1
fi

for destination in Dictate Models Settings; do
    tap_text "$destination" || {
        echo "android-screens: no \"$destination\" node on screen" >&2
        exit 1
    }
    sleep 1
    shot "$(printf '%s' "$destination" | tr '[:upper:]' '[:lower:]')"
done
