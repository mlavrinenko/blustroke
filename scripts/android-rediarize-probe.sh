#!/usr/bin/env bash
#
# `just android rediarize-probe` — measure the on-demand re-diarization on an
# attached phone without hand-driving the screen. It injects a synthetic
# stored session (the two-voice fixture repeated, plus a word every five
# seconds), drives the app: Sessions -> open -> Listen -> menu ->
# Re-diarize… -> engine, waits for the pass to finish, and reports which form
# it took — one global pass or 30 s windows — with its RTF and peak RSS, and
# how much of the transcript got a speaker, first and last words included.
#
# The length picks the form: a short session fits the one-pass RAM gate, a
# long one (over roughly 25 minutes on the Honor) runs in windows. Both forms
# relabel the whole recording. The injected session is deleted and the user's
# preferences restored when the script exits.
#
# Usage: scripts/android-rediarize-probe.sh [MINUTES] [BUNDLE]
#
# MINUTES defaults to 12; BUNDLE defaults to the catalog's `default true`
# engine. The device must already carry the app and the bundle: `just android
# probe`, plus `just android model <bundle-id>` and `just android push-models`
# for a non-default engine. Needs a debuggable build (`run-as`). The script
# holds the screen on for the run and, when the phone is locked, buzzes it
# through android-alert.sh and waits for the unlock.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

repo=$(git rev-parse --show-toplevel)
cd "$repo"
. scripts/android-prefs.sh
. scripts/android-awake.sh

pkg=com.blustroke.app
fixture=android/models/sample-two-voices.wav
catalog=android/app/src/main/assets/model-catalog.txt
work=var/rediarize-probe
id=session-rediarize-probe
name=rediarize-probe
minutes=${1:-12}
bundle_arg=${2:-}

die() {
    echo "android-rediarize-probe: $*" >&2
    exit 1
}

case "$minutes" in
*[!0-9]* | "") die "MINUTES '$minutes' is not a number" ;;
esac
minutes=$((10#$minutes))
[ "$minutes" -ge 1 ] || die "MINUTES must be at least 1"

adb get-state >/dev/null 2>&1 || die "no device or emulator attached (adb get-state failed)"
adb shell pm path "$pkg" >/dev/null 2>&1 || die "$pkg is not installed; run \`just android probe\`"
adb shell run-as "$pkg" true >/dev/null 2>&1 || die "$pkg is not debuggable (run-as failed)"
[ -f "$fixture" ] || die "missing $fixture; run \`just android samples\`"

if [ -n "$bundle_arg" ]; then
    bundle=$bundle_arg
    grep -q "^\[diarization $bundle\]$" "$catalog" || die "the catalog carries no diarization bundle '$bundle'"
else
    bundle=$(awk '/^\[/{id=""} /^\[diarization /{id=$2; sub(/\]$/,"",id)} /^default true$/ && id!=""{print id; exit}' "$catalog")
    [ -n "$bundle" ] || die "the catalog carries no diarization bundle"
fi
bundle_name=$(awk -v id="$bundle" '
    $0 == "[diarization " id "]" { found = 1; next }
    found && /^\[/ { exit }
    found && $1 == "name" { $1 = ""; sub(/^ /, ""); print; exit }
' "$catalog")
[ -n "$bundle_name" ] || die "no display name for bundle '$bundle' in the catalog"
dest=/sdcard/Android/data/$pkg/files
adb shell ls "$dest/models/$bundle" 2>/dev/null | grep -q '\.onnx' ||
    die "the bundle is not on the device; run \`just android model $bundle\` and \`just android push-models\`"

echo "bundle: $bundle ($bundle_name), session: ${minutes} min"

# --- the synthetic session ---------------------------------------------------
# One 16 kHz mono 16-bit PCM file of the fixture repeated to length, and a
# word every five seconds across the whole clock: the pass has something to
# relabel from the first second to the last.

mkdir -p "$work"
python3 - "$fixture" "$minutes" "$work/audio.pcm" "$work/meta.json" "$id" "$name" <<'PY'
import json
import sys
import time
import wave

fixture, minutes, pcm_path, meta_path, sid, name = sys.argv[1:7]
with wave.open(fixture, "rb") as wav:
    if (wav.getnchannels(), wav.getsampwidth(), wav.getframerate()) != (1, 2, 16000):
        raise SystemExit("the fixture must be 16 kHz mono 16-bit PCM")
    frames = wav.readframes(wav.getnframes())

samples = int(minutes) * 60 * 16000
with open(pcm_path, "wb") as out:
    written = 0
    while written < samples:
        piece = frames[: (samples - written) * 2]
        out.write(piece)
        written += len(piece) // 2

words = [
    {"text": "probe", "start": float(second), "end": second + 0.5, "speaker": None}
    for second in range(0, int(minutes) * 60, 5)
]
meta = {
    "version": 1,
    "id": sid,
    "name": name,
    "started": int(time.time() * 1000),
    "sampleRate": 16000,
    "samples": samples,
    "text": " ".join(word["text"] for word in words),
    "words": words,
    "settings": None,
}
with open(meta_path, "w", encoding="utf-8") as handle:
    json.dump(meta, handle)
print(f"session: {samples} samples, {len(words)} words")
PY

# --- seed preferences and the session ---------------------------------------

orig=$(mktemp)
have_orig=
if prefs_pull "$pkg" "$orig"; then
    have_orig=1
fi

cleanup() {
    adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
    if [ -n "$have_orig" ]; then
        adb shell run-as "$pkg" tee shared_prefs/blustroke.xml <"$orig" >/dev/null 2>&1 || true
    fi
    adb shell run-as "$pkg" rm -rf "files/sessions/$id" >/dev/null 2>&1 || true
    rm -f "$orig"
}
trap cleanup EXIT

adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
adb shell run-as "$pkg" rm -rf "files/sessions/$id"
adb shell run-as "$pkg" mkdir -p "files/sessions/$id"
adb shell run-as "$pkg" tee "files/sessions/$id/audio.pcm" <"$work/audio.pcm" >/dev/null
adb shell run-as "$pkg" tee "files/sessions/$id/meta.json" <"$work/meta.json" >/dev/null
prefs_seed "$pkg" "$orig" \
    pairing_shown=true \
    diarization_enabled=true \
    diarization_speakers=8 \
    "diarization_bundle=$bundle"

# --- drive the app -----------------------------------------------------------

logfile=$(mktemp)
trap 'rm -f "$logfile"; cleanup' EXIT

wait_log() { # $1 extended regex, $2 timeout seconds
    local waited=0
    while [ "$waited" -lt "$2" ]; do
        adb logcat -d -s BlustrokeService:I >"$logfile" 2>/dev/null || true
        if grep -qE "$1" "$logfile"; then
            return 0
        fi
        sleep 2
        waited=$((waited + 2))
    done
    return 1
}

vmhwm() { # the app process's peak RSS in KB, or 0
    local pid
    pid=$(adb shell pidof "$pkg" 2>/dev/null | tr -d '\r')
    [ -n "$pid" ] || {
        echo 0
        return
    }
    adb shell cat "/proc/$pid/status" 2>/dev/null | awk '/VmHWM/{print $2}'
}

just device wake >/dev/null
awake_hold
awake_wait
adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
adb logcat -c
adb shell am start -W -n "$pkg/.MainActivity" >/dev/null

just device wait-text "Sessions" 60 >/dev/null
just device tap-text "Sessions" >/dev/null
just device wait-text "$name" 30 >/dev/null
just device tap-text "$name" >/dev/null
just device wait-text "Listen" 60 >/dev/null
just device tap-text "Listen" >/dev/null
wait_log "mic capture started" 180 || die "the phone never started capturing; see \`just android logs\`"

echo "opened the session; re-diarizing with $bundle_name"
just device tap-text "More" >/dev/null
just device wait-text "Re-diarize" 15 >/dev/null
just device tap-text "Re-diarize" >/dev/null
just device wait-text "$bundle_name" 15 >/dev/null
before=$(vmhwm)
just device tap-text "$bundle_name" >/dev/null
# The plan line is read now: a long pass logs enough to push it out of the
# logcat ring before the pass finishes.
wait_log "diarization: re-diarizing" 60 || die "the pass never started; see \`just android logs\`"
path=$(grep -oE 're-diarizing [0-9.]+s with [^ ]+ \((one pass|windows), [^)]*\)' "$logfile" | tail -n 1)
[ -n "$path" ] || die "the pass logged no plan line"
timeout_s=$((minutes * 60 * 2 + 180))
wait_log "diarization: (windowed )?session labels applied" "$timeout_s" ||
    die "the pass did not finish within ${timeout_s}s; see \`just android logs\`"
after=$(vmhwm)

# --- report ------------------------------------------------------------------

pass=$(grep -E 'diarization: (windowed )?session [0-9.]+s audio in' "$logfile" | tail -n 1)
[ -n "$pass" ] || die "the pass logged no RTF line"

adb exec-out run-as "$pkg" cat "files/sessions/$id/meta.json" >"$work/result.json"
python3 - "$work/result.json" "$minutes" "$before" "$after" "$path" "$pass" <<'PY'
import json
import re
import sys

meta_path, minutes, before, after, path, pass_line = sys.argv[1:7]
with open(meta_path, encoding="utf-8") as handle:
    meta = json.load(handle)

words = meta["words"]
labelled = [word for word in words if word.get("speaker") is not None]
speakers = sorted({word["speaker"] for word in labelled})
total = int(minutes) * 60
print(f"form: {path}")
print(f"pass: {pass_line.strip()}")
if labelled:
    print(
        f"coverage: {len(labelled)}/{len(words)} words labelled "
        f"({labelled[0]['start']:.1f}s..{labelled[-1]['end']:.1f}s of {total}s), speakers {speakers}"
    )
else:
    print(f"coverage: 0/{len(words)} words labelled")
delta = (int(after) - int(before)) / 1024.0
print(f"peak RSS: {int(after) / 1024.0:.0f} MB (before the pass {int(before) / 1024.0:.0f} MB, delta {delta:+.0f} MB)")

failures = []
if not labelled:
    failures.append("no word got a speaker")
elif labelled[0]["start"] > 60 or labelled[-1]["end"] < total - 60:
    failures.append("the labels do not reach both ends of the session")
if failures:
    print("FAIL: " + "; ".join(failures))
    sys.exit(1)
PY

echo "rediarize probe: ok"
