#!/usr/bin/env bash
#
# `just android live-probe` — measure live speaker colouring end to end on an
# attached phone. It synthesizes a two-voice fixture (a man and a woman, same
# language, alternating turns) with the OpenAI-shaped TTS server the dev shell
# already points at, pushes it, then drives the app's WAV probe with
# `--ez live true`. That probe runs the fixture through the production
# `DiarizationPass` live layer at real-time cadence and logs the words as they
# were coloured while still being recognized (`live words:`) and after the
# accurate pass (`live final:`). Both are scored against the fixture's turn
# table, so a regression in either the live layer or the session book shows up
# as a dropped score.
#
# The fixture is generated, never committed (the repository is published) and
# needs only the TTS server: no sox/ffmpeg, the assembler is Python stdlib.
# LIVE_FIXTURE names an existing fixture (with its `.turns`) to reuse instead;
# LIVE_FIXTURE_FORCE=1 regenerates. The script loads the model into the server
# before synthesizing, so a cold server is fine; TTS_MODEL_PATH and
# TTS_MODEL_FAMILY override the load request. TTS_MODEL/TTS_MAN_VOICE/
# TTS_WOMAN_VOICE default to audio.cpp's Qwen3 CustomVoice speakers.
#
# Needs a debuggable build and the diarization bundle on the device:
# `just android install`, `just android push-models` and `just android model
# <bundle>` first. The device must be awake and unlocked: the script holds the
# screen on for the run, and buzzes the phone through android-alert.sh and
# waits when the keyguard is up.
#
# Usage: scripts/android-live-probe.sh [BUNDLE] [CAP]
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

repo=$(git rev-parse --show-toplevel)
cd "$repo"
. scripts/android-prefs.sh
. scripts/android-awake.sh

pkg=com.blustroke.app
fixture=${LIVE_FIXTURE:-sample-live-voices.wav}
stems=${fixture%.wav}
turns="android/models/$stems.turns"
wav="android/models/$fixture"
catalog=android/app/src/main/assets/model-catalog.txt
dest=/sdcard/Android/data/$pkg/files
url=${TTS_URL:-http://faex:8086}
tts_model=${TTS_MODEL:-qwen3-tts-1.7b-custom}
tts_model_path=${TTS_MODEL_PATH:-models/Qwen3-TTS-12Hz-1.7B-CustomVoice-GGUF}
tts_family=${TTS_MODEL_FAMILY:-qwen3_tts}
man_voice=${TTS_MAN_VOICE:-aiden}
woman_voice=${TTS_WOMAN_VOICE:-serena}
timeout_s=300

case "${1:-}" in
-h | --help)
    echo "usage: scripts/android-live-probe.sh [BUNDLE] [CAP]" >&2
    exit 0
    ;;
esac

bundle=${1:-}
cap=${2:-8}
case "$cap" in
*[!0-9]*) echo "android-live-probe: cap '$cap' is not a number" >&2; exit 1 ;;
esac

die() {
    echo "android-live-probe: $*" >&2
    exit 1
}

adb get-state >/dev/null 2>&1 || die "no device or emulator attached (adb get-state failed)"
adb shell pm path "$pkg" >/dev/null 2>&1 || die "$pkg is not installed; run \`just android install\`"
adb shell run-as "$pkg" true >/dev/null 2>&1 || die "$pkg is not debuggable (run-as failed)"

if [ -n "$bundle" ]; then
    grep -q "^\[diarization $bundle\]$" "$catalog" || die "the catalog carries no diarization bundle '$bundle'"
else
    bundle=$(awk '/^\[/{id=""} /^\[diarization /{id=$2; sub(/\]$/,"",id)} /^default true$/ && id!=""{print id; exit}' "$catalog")
    bundle=${bundle:-$(sed -n 's/^\[diarization \(.*\)\]$/\1/p' "$catalog" | head -n 1)}
    [ -n "$bundle" ] || die "the catalog carries no diarization bundle"
fi
echo "bundle: $bundle, cap: $cap"

# Loads $tts_model into the server, which starts with no model loaded. The
# endpoint is idempotent, so a warm server answers `loaded:true` too.
load_tts_model() {
    local answer
    answer=$(curl -sS -m 120 -H 'Content-Type: application/json' \
        --data-binary "$(jq -n --arg id "$tts_model" --arg path "$tts_model_path" --arg family "$tts_family" \
            '{id:$id,path:$path,family:$family,task:"tts",mode:"offline"}')" \
        "$url/v1/models/load") || die "TTS server $url is unreachable"
    case "$answer" in
    *'"loaded":true'*) ;;
    *) die "TTS server could not load $tts_model: $answer" ;;
    esac
}

# Two voices, same language, alternating: the hard case for a session book that
# must keep a man and a woman apart. The texts differ per turn so the
# recognizer emits words in both.
generate_fixture() {
    load_tts_model
    local raw
    raw=$(mktemp -d)
    local man="The quick brown fox jumps over the lazy dog. I will send the report before the meeting starts."
    local woman="I left the keys on the kitchen table this morning. Please call me when you reach the office."
    local -a voices=("$man_voice" "$woman_voice" "$man_voice" "$woman_voice")
    local -a texts=("$man" "$woman" "$man" "$woman")
    local i=0
    for i in 0 1 2 3; do
        curl -sS -o "$raw/$i.wav" -H 'Content-Type: application/json' \
            --data-binary "$(jq -n --arg m "$tts_model" --arg t "${texts[$i]}" \
                --arg s "${voices[$i]}" '{model:$m,input:$t,options:{speaker:$s}}')" \
            "$url/v1/audio/speech" || die "TTS server $url is unreachable"
        [ "$(head -c 4 "$raw/$i.wav")" = RIFF ] || die "TTS server did not answer WAV: $(head -c 200 "$raw/$i.wav")"
        i=$((i + 1))
    done
    mkdir -p android/models
    python3 - "$raw" "$wav" "$turns" <<'PY'
import array
import os
import sys
import wave

raw, out, turns_path = sys.argv[1:4]
files = [os.path.join(raw, f"{i}.wav") for i in range(4)]
gap = int(0.4 * 16000)


def load(path):
    with wave.open(path, "rb") as source:
        channels, width, rate = source.getnchannels(), source.getsampwidth(), source.getframerate()
        data = source.readframes(source.getnframes())
    if width != 2:
        raise SystemExit(f"{path}: only 16-bit PCM supported, got {width * 8}-bit")
    samples = array.array("h")
    samples.frombytes(data)
    if channels > 1:
        samples = array.array("h", [sum(samples[i : i + channels]) // channels for i in range(0, len(samples), channels)])
    if rate != 16000:
        resampled = array.array("h", [0]) * (len(samples) * 16000 // rate)
        for i in range(len(resampled)):
            pos = i * rate / 16000
            lo = int(pos)
            hi = min(lo + 1, len(samples) - 1)
            frac = pos - lo
            resampled[i] = int(samples[lo] * (1 - frac) + samples[hi] * frac)
        samples = resampled
    return samples


frames = []
rows = []
at = 0
for index, path in enumerate(files):
    clip = load(path)
    rows.append((at, at + len(clip), index % 2 + 1))
    frames.append(clip)
    at += len(clip)
    if index < len(files) - 1:
        frames.append(array.array("h", [0]) * gap)
        at += gap
with wave.open(out, "wb") as sink:
    sink.setnchannels(1)
    sink.setsampwidth(2)
    sink.setframerate(16000)
    for frame in frames:
        sink.writeframes(frame.tobytes())
with open(turns_path, "w", encoding="utf-8") as handle:
    for start, end, speaker in rows:
        handle.write(f"{start / 16000:.2f} {end / 16000:.2f} {speaker}\n")
print(f"live probe fixture: {out} ({at / 16000:.2f}s, {len(rows)} turns)")
PY
    rm -rf "$raw"
}

if [ ! -f "$wav" ] || [ ! -f "$turns" ] || [ "${LIVE_FIXTURE_FORCE:-0}" = 1 ]; then
    generate_fixture
else
    echo "fixture: keeping $wav (set LIVE_FIXTURE_FORCE=1 to regenerate)"
fi

adb push "$wav" "$dest/" >/dev/null
[ -f "$turns" ] || die "missing $turns"

orig=$(mktemp)
have_orig=
if adb exec-out run-as "$pkg" cat shared_prefs/blustroke.xml >"$orig" 2>/dev/null && [ -s "$orig" ]; then
    have_orig=1
fi
logfile=$(mktemp)
cleanup() {
    adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
    if [ -n "$have_orig" ]; then
        adb shell run-as "$pkg" tee shared_prefs/blustroke.xml <"$orig" >/dev/null 2>&1 || true
    fi
    rm -f "$logfile" "$orig"
}
trap cleanup EXIT

# Seed the diarization keys, keeping the user's other prefs.
patched=$(mktemp)
prefs_pull "$pkg" "$patched" || true
prefs_seed "$pkg" "$patched" \
    pairing_shown=true \
    diarization_enabled=true \
    diarization_live=true \
    "diarization_speakers=$cap" \
    "diarization_bundle=$bundle"
rm -f "$patched"

# A sleeping Honor never delivers the activity; wake it first. A force-stop
# guarantees the probe's extras are read by a fresh activity, not delivered to
# a stale top-most one.
awake_hold
awake_wait
adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
adb shell wm dismiss-keyguard >/dev/null 2>&1 || true
adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
adb logcat -c
adb shell am start -n "$pkg/.MainActivity" \
    --ez autorun true --ez live true --es wavfile "$fixture" >/dev/null

waited=0
while [ "$waited" -lt "$timeout_s" ]; do
    adb logcat -d -s BlustrokeProbe:I >"$logfile"
    if grep -q 'live done:' "$logfile"; then
        break
    fi
    sleep 2
    waited=$((waited + 2))
done
grep -q 'live done:' "$logfile" || die "the live probe did not finish within ${timeout_s}s"
grep -E 'diarization: live|live words:|live final:|live done:' "$logfile" | sed 's/^/  /'

python3 - "$logfile" "$turns" <<'PY'
import itertools
import re
import sys

log_path, turns_path = sys.argv[1], sys.argv[2]
lines = open(log_path, encoding="utf-8", errors="replace").read().splitlines()

turns = []
with open(turns_path, encoding="utf-8") as handle:
    for line in handle:
        parts = line.split()
        if len(parts) == 3:
            turns.append((float(parts[0]), float(parts[1]), int(parts[2])))


def parse_words(line, marker):
    items = []
    for token in line.split(marker, 1)[1].split():
        match = re.match(r"^(.*):(\d+|-)(?:@([0-9.]+)-([0-9.]+))?$", token)
        if match:
            speaker = None if match.group(2) == "-" else int(match.group(2))
            items.append((speaker, float(match.group(3) or 0.0), float(match.group(4) or 0.0)))
    return items


def score(items):
    expected = []
    for _, start, end in items:
        best, overlap = None, 0.0
        for turn_start, turn_end, speaker in turns:
            hit = max(0.0, min(end, turn_end) - max(start, turn_start))
            if hit > overlap:
                best, overlap = speaker, hit
        expected.append(best)
    observed = sorted({speaker for speaker, _, _ in items if speaker is not None})
    wanted = sorted({speaker for speaker in expected if speaker is not None})
    mapping = dict(zip(observed, wanted))
    if len(observed) <= 4 and len(observed) == len(wanted):
        best_score = -1
        for order in itertools.permutations(wanted):
            candidate = dict(zip(observed, order))
            hits = sum(
                1
                for (speaker, _, _), want in zip(items, expected)
                if want is not None and candidate.get(speaker) == want
            )
            if hits > best_score:
                best_score, mapping = hits, candidate
    scored = [(speaker, want) for (speaker, _, _), want in zip(items, expected) if want is not None]
    matched = sum(1 for speaker, want in scored if mapping.get(speaker) == want)
    return matched, len(scored), observed, mapping


def report(label, items):
    if not items:
        print(f"{label}: no words")
        return
    matched, total, observed, mapping = score(items)
    accuracy = matched / total if total else 0.0
    print(
        f"{label}: {matched}/{total} words ({accuracy * 100:.1f}%), "
        f"observed ids {observed} -> fixture ids {[mapping[i] for i in observed]}"
    )


live = []
for line in lines:
    if "live words:" in line:
        live.extend(parse_words(line, "live words:"))
report("live (as coloured while speaking)", live)

finals = [parse_words(line, "live final:") for line in lines if "live final:" in line]
report("final (accurate pass)", finals[-1] if finals else [])
PY
