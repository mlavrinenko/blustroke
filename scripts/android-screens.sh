#!/usr/bin/env bash
#
# `just android screens`: boot a headless x86_64 AVD, install the debug APK,
# walk the four bottom-bar destinations and capture one PNG each into
# var/screens/. With diarization seeded on it also captures the Dictate
# overflow with its export items and the Settings diarization section; a
# refused keycap send materializes a session so the session line's New/Close
# icons, their 48 dp targets and their confirms are captured and checked. It
# then proves the Dictate header names the active model, and finally switches
# the appearance to Dark to prove the picker repaints the app. Review evidence,
# not a gate: it needs /dev/kvm and the first run pays for the AVD and its boot
# snapshot.
#
# All emulator state stays inside the checkout's gitignored var/: the AVD, its
# `screens` snapshot and boot stamp under var/android, the PNGs and the
# emulator log under var/screens. The SDK calls below use the emulator SDK
# (ANDROID_EMULATOR_HOME, flake.nix), which carries the system image; the
# app's compile SDK is not involved after the build. The emulator gets its own
# port and the script refuses to touch another one.
#
# The first run cold-boots and saves a `screens` snapshot, stamped with the
# emulator version and system image; later runs load it in seconds. The APK is
# reinstalled only while the installed copy is older than the built one, but
# `pm clear` always runs, so the rendered state is unchanged. Set
# BLUSTROKE_SCREENS_COLD=1 to force the cold path (and rebuild the snapshot).

set -euo pipefail

repo=$(git rev-parse --show-toplevel)
cd "$repo"

: "${ANDROID_EMULATOR_HOME:?run through \`just android screens\` in the dev shell}"

apk=android/app/build/outputs/apk/debug/app-debug.apk
pkg=com.blustroke.app
out=var/screens
avd=blustroke-x86_64
image='system-images;android-35;google_apis;x86_64'
port=5554
serial=emulator-$port
snapshot=screens
# The first-run pairing overlay's "Skip for now" button sits at a fixed point
# on the pinned pixel_6 profile; the hierarchy dump after the tap verifies the
# dismissal and falls back to the button's node if it is still up.
overlay_x=540
overlay_y=1215
# Selected-indicator probe: a point inside the bar item's indicator pill, off
# the icon glyph, midway through it vertically (1080x2400 pixel_6 profile).
probe_x_offset=48
probe_y=2200
# Material's minimum touch target, 48 dp at the pinned profile's 2.625 density.
touch_target_min_px=126

[ -f "$apk" ] || {
    echo "android-screens: $apk is missing; run \`just android build\` first" >&2
    exit 1
}
if adb devices | grep -q "^$serial[[:space:]]"; then
    echo "android-screens: $serial is already in use; stop that emulator first" >&2
    exit 1
fi

# Its own AVD home under the shared state root: the screens AVD must not be
# the dev AVD of the same name, whose installed app and seeded preferences
# would make a screenshot depend on what the last probe did. The state root is
# the primary checkout's var/state, so the AVD survives `just land`.
export ANDROID_USER_HOME="${BLUSTROKE_STATE:-$repo/var/state}/screens"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
export ANDROID_HOME="$ANDROID_EMULATOR_HOME"
export ANDROID_SDK_ROOT="$ANDROID_EMULATOR_HOME"
mkdir -p "$out" "$ANDROID_AVD_HOME"

tmpdir=$(mktemp -d)
emu_pid=
save_snapshot=

adb_() { adb -s "$serial" "$@"; }

# Ask the emulator to quit, then escalate, and only return once the port is
# free so the next run's "in use" guard cannot trip over a corpse. A snapshot
# has already been saved explicitly by then, so `emu kill` need not linger.
stop_emulator() {
    [ -n "$emu_pid" ] || return 0
    adb_ emu kill >/dev/null 2>&1 || true
    for _ in 1 2 3 4; do
        kill -0 "$emu_pid" 2>/dev/null || break
        sleep 0.5
    done
    if kill -0 "$emu_pid" 2>/dev/null; then
        kill "$emu_pid" >/dev/null 2>&1 || true
        sleep 0.5
    fi
    kill -9 "$emu_pid" >/dev/null 2>&1 || true
    wait "$emu_pid" 2>/dev/null || true
    emu_pid=
    for _ in $(seq 1 20); do
        adb devices | grep -q "^$serial[[:space:]]" || break
        sleep 0.5
    done
}

cleanup() {
    local status=$?
    stop_emulator
    rm -rf "$tmpdir"
    return "$status"
}
trap cleanup EXIT

# Dump the uiautomator hierarchy into $tmpdir/window.xml.
dump_hierarchy() {
    adb_ shell uiautomator dump /data/local/tmp/window.xml >/dev/null 2>&1 || true
    adb_ exec-out cat /data/local/tmp/window.xml >"$tmpdir/window.xml" 2>/dev/null || true
    [ -s "$tmpdir/window.xml" ]
}

# Parse the dump into the globals below. Each bottom-bar label resolves to its
# lowest node (the bar, not a screen title above it); the selected node's
# x-range says which destination is active; Skip is the overlay button.
declare -A tap_x=() tap_y=()
skip_x= skip_y= sel_x1= sel_x2= parsed_bar=
parse_hierarchy() {
    local -A new_x=() new_y=()
    skip_x= skip_y= sel_x1= sel_x2= parsed_bar=
    while IFS=$'\t' read -r key a b; do
        case $key in
        Dictate | Sessions | Models | Settings)
            new_x[$key]=$a
            new_y[$key]=$b
            ;;
        Skip)
            skip_x=$a
            skip_y=$b
            ;;
        selected)
            sel_x1=$a
            sel_x2=$b
            ;;
        esac
    done < <(python3 - "$tmpdir/window.xml" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)

bounds = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
wanted = {
    "Dictate": "Dictate",
    "Sessions": "Sessions",
    "Models": "Models",
    "Settings": "Settings",
    "Skip": "Skip for now",
}
found = {key: [] for key in wanted}
selected = []
for node in root.iter("node"):
    match = bounds.match(node.get("bounds", ""))
    if not match:
        continue
    x1, y1, x2, y2 = (int(part) for part in match.groups())
    text, desc = node.get("text", ""), node.get("content-desc", "")
    for key, label in wanted.items():
        if label in (text, desc):
            found[key].append(((y1 + y2) // 2, (x1 + x2) // 2))
    # The active destination is the only selected node down in the bar.
    if node.get("selected") == "true" and y1 > 2100 and x2 - x1 > 200:
        selected.append((x1, x2))
for key, hits in found.items():
    if hits:
        y, x = max(hits)
        print(f"{key}\t{x}\t{y}")
if selected:
    print(f"selected\t{selected[0][0]}\t{selected[0][1]}")
PY
    )
    # Only a dump that carries the whole bar replaces the cached centres; a
    # failed parse must not strand the next tap with no coordinates.
    if [ -n "${new_x[Dictate]:-}" ] && [ -n "${new_x[Sessions]:-}" ] && [ -n "${new_x[Models]:-}" ] && [ -n "${new_x[Settings]:-}" ]; then
        tap_x=() tap_y=()
        local key
        for key in "${!new_x[@]}"; do
            tap_x[$key]=${new_x[$key]}
            tap_y[$key]=${new_y[$key]}
        done
        parsed_bar=1
    fi
}

# A hierarchy read that proves the four destinations are on screen. The one
# dump a happy run makes; only an overlay or a failed tap pays for another.
dump_and_parse() {
    dump_hierarchy || return 1
    parse_hierarchy
    [ -n "$parsed_bar" ]
}

# Whether the last parsed dump has $1 as the active destination.
selected_is() {
    [ -n "$sel_x1" ] || return 1
    [ "${tap_x[$1]}" -ge "$sel_x1" ] && [ "${tap_x[$1]}" -le "$sel_x2" ]
}

# Cheap readiness poll: read the rendered selected indicator from a raw
# screencap. Exactly one fourth of the bar carries the pill, so $1 is selected
# when its sample differs from the other three and theirs agree. Theme-agnostic,
# and ~5x cheaper than a uiautomator dump.
pixel_is_selected() {
    adb_ exec-out screencap >"$tmpdir/raw.bin" 2>/dev/null || return 1
    python3 - "$tmpdir/raw.bin" "$1" "$probe_y" "$probe_x_offset" \
        "${tap_x[Dictate]}" "${tap_x[Sessions]}" "${tap_x[Models]}" "${tap_x[Settings]}" <<'PY'
import struct
import sys

path, dest = sys.argv[1], sys.argv[2]
y, dx = int(sys.argv[3]), int(sys.argv[4])
names = ("Dictate", "Sessions", "Models", "Settings")
xs = dict(zip(names, (int(v) for v in sys.argv[5:9])))
with open(path, "rb") as handle:
    data = handle.read()
if len(data) < 12:
    sys.exit(1)
width, height, _ = struct.unpack_from("<III", data, 0)
if len(data) < 12 + width * height * 4:
    sys.exit(1)


def pixel(cx):
    offset = 12 + (y * width + cx + dx) * 4
    return struct.unpack_from("<BBBB", data, offset)[:3]


odd = pixel(xs[dest])
others = [pixel(cx) for name, cx in xs.items() if name != dest]
sys.exit(0 if odd != others[0] and all(other == others[0] for other in others) else 1)
PY
}

# Tap a destination from the cached centre and wait for it to become active.
# The rendered probe is the fast path; when it trails or a tap misses, the
# hierarchy is authoritative and re-resolves a stale centre for the retry.
select_destination() {
    local dest=$1 attempt poll
    for attempt in 1 2 3; do
        adb_ shell input tap "${tap_x[$dest]}" "${tap_y[$dest]}" >/dev/null
        for poll in $(seq 1 8); do
            if pixel_is_selected "$dest"; then
                return 0
            fi
            sleep 0.25
        done
        if dump_and_parse && selected_is "$dest"; then
            return 0
        fi
    done
    return 1
}

# Capture the screen to var/screens/<name>.png and refuse a non-PNG.
shot() {
    local name=$1
    adb_ exec-out screencap -p >"$out/$name.png"
    if [ "$(od -An -N4 -tx1 "$out/$name.png" | tr -d ' \n')" != 89504e47 ]; then
        echo "android-screens: $out/$name.png is not a PNG; see $out/emulator.log" >&2
        exit 1
    fi
    echo "captured $out/$name.png"
}

# Poll adb for the focused app window instead of sleeping a fixed interval.
wait_for_focus() {
    local tries=${1:-40}
    for _ in $(seq 1 "$tries"); do
        adb_ shell dumpsys window 2>/dev/null | grep -q "mCurrentFocus=.*$pkg" && return 0
        sleep 0.5
    done
    return 1
}

# The first hierarchy node whose text or content description is exactly $1, as
# "centre-x centre-y width height" on one line; empty when none carries it.
# Exact, not contains: the Dictate screen's model-missing warning embeds the
# model name, and a contains match would pick that paragraph up instead of the
# header line. The description arm finds the unlabelled overflow icon. With $2
# `clickable`, the bounds are the nearest clickable ancestor's, so a touch
# target is measured at the button and not the inner glyph that carries the
# content description.
find_node() {
    [ -n "$1" ] || return 0
    python3 - "$tmpdir/window.xml" "$1" "${2:-}" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)
want, climb = sys.argv[2], sys.argv[3] == "clickable"
bounds = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
parents = {child: parent for parent in root.iter("node") for child in parent}
for node in root.iter("node"):
    if want not in (node.get("text", ""), node.get("content-desc", "")):
        continue
    target = node
    if climb:
        while target is not None and target.get("clickable") != "true":
            target = parents.get(target)
        if target is None:
            target = node
    match = bounds.match(target.get("bounds", ""))
    if match:
        x1, y1, x2, y2 = (int(part) for part in match.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2, x2 - x1, y2 - y1)
        break
PY
}

# The first node whose text contains $1, as `x y w h`; empty when none does.
find_node_like() {
    [ -n "$1" ] || return 0
    python3 - "$tmpdir/window.xml" "$1" <<'PY'
import re
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    sys.exit(0)
want = sys.argv[2]
bounds = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
for node in root.iter("node"):
    if want not in node.get("text", ""):
        continue
    match = bounds.match(node.get("bounds", ""))
    if match:
        x1, y1, x2, y2 = (int(part) for part in match.groups())
        print((x1 + x2) // 2, (y1 + y2) // 2, x2 - x1, y2 - y1)
        break
PY
}

# The catalog's display name for entry $1, or the default entry for the
# literal `default`. The header renders what the app parses, so the script
# reads the same asset rather than restating names that would drift. A
# `[diarization]` bundle is a section too, so its lines cannot smear into the
# display name of the model declared before it.
catalog_name() {
    python3 - android/app/src/main/assets/model-catalog.txt "$1" <<'PY'
import re
import sys

blocks = re.split(r"^\[(?:model|diarization) ", open(sys.argv[1], encoding="utf-8").read(), flags=re.M)[1:]
entries = {}
for block in blocks:
    ident, _, body = block.partition("]")
    entries[ident.strip()] = dict(line.split(" ", 1) for line in body.splitlines() if " " in line)
want = sys.argv[2]
if want == "default":
    print(next(fields["name"] for fields in entries.values() if fields.get("default") == "true"))
else:
    print(entries[want]["name"])
PY
}

# Turn diarization on as the Settings switch would, so the Dictate menu and the
# Settings section render in their enabled state. The models are not
# downloaded: the menu items exist regardless and stay disabled until labels
# arrive, which a fresh headless transcript never produces.
seed_diarization() {
    adb_ shell am force-stop "$pkg"
    adb_ shell run-as "$pkg" mkdir -p shared_prefs
    adb_ shell run-as "$pkg" tee shared_prefs/blustroke.xml >/dev/null <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="pairing_shown" value="true" />
    <boolean name="diarization_enabled" value="true" />
    <string name="diarization_format">json</string>
</map>
XML
    adb_ shell am start -W -n "$pkg/.MainActivity" >/dev/null
    wait_for_focus || {
        echo "android-screens: $pkg never took focus after seeding diarization; see $out/emulator.log" >&2
        exit 1
    }
    sleep 0.5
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

# The snapshot is disposable derived state. Stamp it with what produced it and
# rebuild whenever the emulator or the system image moves; a missing stamp or
# snapshot is a cold boot by construction.
snapshot_dir="$ANDROID_AVD_HOME/$avd.avd/snapshots/$snapshot"
stamp_file="$ANDROID_AVD_HOME/$avd.avd/screens.stamp"
snapshot_identity() {
    "$ANDROID_HOME/emulator/emulator" -version 2>&1 | head -n 1
    sed -n 's/^\(abi.type\|tag.id\|image.sysdir.1\)=/\1=/p' "$ANDROID_AVD_HOME/$avd.avd/config.ini"
}

# Boot $1 ("snapshot" or "cold") and wait for sys.boot_completed. Cold boot is
# the slow path (~25 s), snapshot load is a few seconds.
start_emulator() {
    local mode=$1 tries interval
    local -a flags
    if [ "$mode" = snapshot ]; then
        tries=60 interval=1
        flags=(-snapshot "$snapshot" -no-snapshot-save)
        echo "booting $avd from snapshot $snapshot"
    else
        tries=180 interval=2
        flags=(-no-snapshot)
        echo "cold-booting $avd (snapshot $snapshot is saved on the way out)"
    fi
    "$ANDROID_HOME/emulator/emulator" -avd "$avd" \
        -no-window -no-audio -no-boot-anim "${flags[@]}" \
        -gpu swiftshader_indirect -port "$port" \
        >"$out/emulator.log" 2>&1 </dev/null &
    emu_pid=$!
    # Disown so a dying emulator does not print a job-control "Aborted"
    # notice; cleanup still owns the pid and kills it.
    disown "$emu_pid" 2>/dev/null || true
    timeout 300 adb -s "$serial" wait-for-device || return 1
    local booted=
    for _ in $(seq 1 "$tries"); do
        booted=$(adb_ shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
        [ "$booted" = 1 ] && return 0
        kill -0 "$emu_pid" 2>/dev/null || return 1
        sleep "$interval"
    done
    return 1
}

adb start-server >/dev/null

use_snapshot=
if [ -z "${BLUSTROKE_SCREENS_COLD:-}" ] && [ -f "$snapshot_dir/snapshot.pb" ] \
    && [ -f "$snapshot_dir/ram.bin" ] && [ -f "$stamp_file" ] \
    && [ "$(cat "$stamp_file")" = "$(snapshot_identity)" ]; then
    use_snapshot=1
fi

loaded=
if [ -n "$use_snapshot" ]; then
    # A snapshot the emulator rejects does not fail the process: it silently
    # cold-boots from scratch, which the log records. Treat that as a miss and
    # rebuild, so a corrupt snapshot cannot masquerade as a fast boot.
    if start_emulator snapshot && ! grep -q "Failed to load snapshot" "$out/emulator.log"; then
        loaded=1
    else
        echo "android-screens: snapshot $snapshot did not boot; rebuilding cold" >&2
    fi
fi
if [ -z "$loaded" ]; then
    stop_emulator
    rm -rf "$snapshot_dir" "$stamp_file"
    start_emulator cold || {
        echo "android-screens: $avd never reached sys.boot_completed; see $out/emulator.log" >&2
        exit 1
    }
    save_snapshot=1
fi

adb_ shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
adb_ shell wm dismiss-keyguard >/dev/null 2>&1 || true

# Install only when the installed copy is older than the built one: the run
# pays ~3.6 s for a streamed install it does not need after no source change.
# The `pm clear` below still runs, so every run starts from fresh app data.
installed=$(adb_ shell pm path "$pkg" 2>/dev/null | sed -n 's/^package://p' | tr -d '\r' | head -n 1 || true)
installed_mtime=
if [ -n "$installed" ]; then
    installed_mtime=$(adb_ shell stat -c %Y "$installed" 2>/dev/null | tr -d '\r' || true)
fi
if [ -n "$installed_mtime" ] && [ "$installed_mtime" -ge "$(stat -c %Y "$apk")" ]; then
    echo "installed $pkg is current; skipping adb install"
else
    adb_ install -r "$apk"
    # A snapshot load restores the package manager's view, not a later
    # install; rebuild the snapshot so the next warm run sees this APK.
    save_snapshot=1
fi
adb_ shell pm clear "$pkg" >/dev/null
adb_ shell am start -W -n "$pkg/.MainActivity" >/dev/null
wait_for_focus || {
    echo "android-screens: $pkg never took focus; see $out/emulator.log" >&2
    exit 1
}

# The first launch's pairing overlay covers the bar. Dismiss it at the pinned
# point; the dump that follows is the run's one hierarchy read, and it also
# recovers from a late-rendered overlay by tapping the Skip node it finds.
adb_ shell input tap "$overlay_x" "$overlay_y" >/dev/null
# The overlay needs a frame to recompose after the tap; a bounded settle here
# keeps the run at one hierarchy read without an arbitrary wait before it.
sleep 0.5
ready=
for _ in $(seq 1 10); do
    if dump_and_parse && [ -z "$skip_x" ]; then
        ready=1
        break
    fi
    if [ -n "$skip_x" ]; then
        adb_ shell input tap "$skip_x" "$skip_y" >/dev/null
    else
        adb_ shell input tap "$overlay_x" "$overlay_y" >/dev/null
    fi
    sleep 0.5
done
[ -n "$ready" ] || {
    echo "android-screens: the bottom bar never appeared; see $out/emulator.log" >&2
    exit 1
}

# From here the shots carry diarization on, so the Dictate overflow and the
# Settings section are reviewed in the state the feature adds.
seed_diarization

for destination in Dictate Sessions Models Settings; do
    select_destination "$destination" || {
        echo "android-screens: the \"$destination\" destination never became selected" >&2
        exit 1
    }
    shot "$(printf '%s' "$destination" | tr '[:upper:]' '[:lower:]')"
done

# The Dictate overflow with diarization on: Copy and Save diarization sit
# beside the transcript's own items. They are disabled here, because a fresh
# headless transcript has no speaker labels yet.
select_destination Dictate || {
    echo "android-screens: the Dictate destination never became selected" >&2
    exit 1
}
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the Dictate menu" >&2
    exit 1
}
found=$(find_node "More")
[ -n "$found" ] || {
    echo "android-screens: the Dictate overflow is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
sleep 0.3
shot dictate-diarization-menu
adb_ shell input keyevent KEYCODE_BACK >/dev/null
sleep 0.3

# A refused keycap send materializes a session with a NO_LINK badge, so the
# session line renders with no model and no link. Both actions must carry
# their content description and keep Material's 48 dp touch target.
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the session line" >&2
    exit 1
}
found=$(find_node "Enter")
[ -n "$found" ] || {
    echo "android-screens: the Enter keycap is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
# Let the refusal toast fade; it sits over the keybar and would enter the shot.
sleep 2.5
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy after the refused send" >&2
    exit 1
}
shot dictate-session-line
for action in "New session" "Close session"; do
    # Each pass starts from the app's own window, not the last dialog's dump.
    dump_hierarchy || {
        echo "android-screens: cannot dump the hierarchy for the \"$action\" action" >&2
        exit 1
    }
    found=$(find_node "$action" clickable)
    [ -n "$found" ] || {
        echo "android-screens: the \"$action\" action is not on screen" >&2
        exit 1
    }
    read -r x y w h <<<"$found"
    [ "$w" -ge "$touch_target_min_px" ] && [ "$h" -ge "$touch_target_min_px" ] || {
        echo "android-screens: \"$action\" is ${w}x${h}px, under the 48 dp touch target" >&2
        exit 1
    }
    # The action asks before it discards; Cancel is the way out.
    adb_ shell input tap "$x" "$y" >/dev/null
    sleep 0.4
    dump_hierarchy || {
        echo "android-screens: cannot dump the hierarchy for the \"$action\" confirm" >&2
        exit 1
    }
    [ -n "$(find_node "Cancel")" ] || {
        echo "android-screens: the \"$action\" confirm is not on screen" >&2
        exit 1
    }
    shot "dictate-$(printf '%s' "$action" | tr '[:upper:] ' '[:lower:]-')"
    adb_ shell input keyevent KEYCODE_BACK >/dev/null
    sleep 0.3
done

# The Settings section in its enabled state: the switch on, the bundle's
# download row and the cap and colour controls.
select_destination Settings || {
    echo "android-screens: the Settings destination never became selected" >&2
    exit 1
}
# The section list is grouped, so Diarization sits below the fold.
adb_ shell input swipe 540 1700 540 900 300 >/dev/null
sleep 0.4
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the diarization section" >&2
    exit 1
}
found=$(find_node "Diarization")
[ -n "$found" ] || {
    echo "android-screens: the Diarization settings row is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
sleep 0.5
shot settings-diarization
adb_ shell input keyevent KEYCODE_BACK >/dev/null
sleep 0.3

# The Dictate header names the model and its languages on one line, and the
# stroke sits above it. Both are the screen's identity, so a regression there
# is worth failing on.
select_destination Dictate || {
    echo "android-screens: the Dictate destination never became selected" >&2
    exit 1
}
default_name=$(catalog_name default)
[ -n "$default_name" ] || {
    echo "android-screens: the catalog has no default model name" >&2
    exit 1
}
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the Dictate header" >&2
    exit 1
}
[ -n "$(find_node_like "$default_name")" ] || {
    echo "android-screens: the Dictate header does not name the active model" >&2
    exit 1
}

# The appearance picker: both schemes, System and Custom, and the proof that
# choosing Dark repaints the app rather than one screen. It runs last so every
# capture above stays in the default scheme, which follows the emulator's own
# day setting.
select_destination Settings || {
    echo "android-screens: the Settings destination never became selected" >&2
    exit 1
}
adb_ shell input swipe 540 1700 540 900 300 >/dev/null
sleep 0.4
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the appearance section" >&2
    exit 1
}
found=$(find_node "Appearance")
[ -n "$found" ] || {
    echo "android-screens: the Appearance settings row is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
sleep 0.5
shot settings-appearance
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the mode chips" >&2
    exit 1
}
found=$(find_node "Dark")
[ -n "$found" ] || {
    echo "android-screens: the Dark chip is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
sleep 0.6
shot settings-appearance-dark
adb_ shell input keyevent KEYCODE_BACK >/dev/null
sleep 0.3
select_destination Dictate || {
    echo "android-screens: the Dictate destination never became selected" >&2
    exit 1
}
shot dictate-dark

# System follows the phone: flip the emulator's own night setting while the app
# is in System mode and the page must follow without a restart. The setting is
# restored before the run ends so the next run starts light.
select_destination Settings || {
    echo "android-screens: the Settings destination never became selected" >&2
    exit 1
}
adb_ shell input swipe 540 1700 540 900 300 >/dev/null
sleep 0.4
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the system mode check" >&2
    exit 1
}
found=$(find_node "Appearance")
[ -n "$found" ] || {
    echo "android-screens: the Appearance settings row is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
sleep 0.5
dump_hierarchy || {
    echo "android-screens: cannot dump the hierarchy for the System chip" >&2
    exit 1
}
found=$(find_node "System")
[ -n "$found" ] || {
    echo "android-screens: the System chip is not on screen" >&2
    exit 1
}
read -r x y w h <<<"$found"
adb_ shell input tap "$x" "$y" >/dev/null
sleep 0.5
adb_ shell cmd uimode night yes >/dev/null
sleep 1.2
shot settings-appearance-system-dark
adb_ shell cmd uimode night no >/dev/null
sleep 1.2
shot settings-appearance-system-light

# Build the snapshot on the way out of a cold run, so the next run is warm.
# Stamping only after a completed save keeps a half-written snapshot from
# being trusted.
if [ -n "$save_snapshot" ]; then
    if adb_ emu avd snapshot save "$snapshot" >/dev/null 2>&1; then
        snapshot_identity >"$stamp_file"
        echo "saved snapshot $snapshot"
    else
        echo "android-screens: could not save snapshot $snapshot; the next run will cold-boot" >&2
    fi
fi
