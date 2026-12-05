#!/usr/bin/env bash
#
# `just android diarize-probe` — measure the diarization bundle on an attached
# phone without touching the screen. It runs the WAV probe twice: once with
# diarization off, for the streaming-only peak RSS, then once per speaker cap
# over the synthetic four-voice fixture (English, Russian, Chinese, Spanish).
# Each run seeds the diarization preferences, launches
# `--ez autorun true --es wavfile …`, waits for the probe's final line and
# reports the aggregate diarization RTF, the per-segment latency, the peak RSS
# against the baseline and the word-level speaker accuracy against the
# fixture's turn table. The user's preferences are restored on exit.
# `DIARIZE_MODEL` seeds `active_model` instead of the phone's pick: point it at
# a pinned offline entry (`whisper-base-en-int8`) to run the same probe through
# the offline engine, whose production split path decodes each diarizer unit;
# the report then reads the offline decode lines and scores the same labels.
#
# The device must already carry the app, the active model, the chosen
# diarization bundle and the fixture: `just android model <bundle-id>`, then
# `just android samples`, then `just android probe` (or `just android install`
# and `just android push-models`). Needs a debuggable build (`run-as`). The
# script holds the screen on for the run and, when the phone is locked, buzzes
# it through android-alert.sh and waits for the unlock.
#
# Usage: scripts/android-diarization-probe.sh [BUNDLE] [CAP…]
#
# BUNDLE defaults to the catalog's `default true` bundle. CAP defaults to 8
# then 2. `DIARIZE_FIXTURE` picks another fixture from android/models (with its
# `.turns` table), e.g. `sample-two-voices-en-ru.wav`. The printed numbers feed
# docs/android-diarization.md and the bundle's `rtf` and `memory` catalog
# lines.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

repo=$(git rev-parse --show-toplevel)
cd "$repo"
. scripts/android-prefs.sh
. scripts/android-awake.sh

pkg=com.blustroke.app
fixture=${DIARIZE_FIXTURE:-sample-four-voices.wav}
model=${DIARIZE_MODEL:-}
turns="android/models/${fixture%.wav}.turns"
catalog=android/app/src/main/assets/model-catalog.txt
dest=/sdcard/Android/data/$pkg/files
timeout_s=300

case "${1:-}" in
-h | --help)
    echo "usage: scripts/android-diarization-probe.sh [BUNDLE] [CAP…]" >&2
    exit 0
    ;;
esac

bundle=
if [ $# -gt 0 ]; then
    case "$1" in
    *[!0-9]*) bundle=$1; shift ;;
    esac
fi
caps=("$@")
if [ ${#caps[@]} -eq 0 ]; then
    caps=(8 2)
fi

die() {
    echo "android-diarization-probe: $*" >&2
    exit 1
}

for cap in "${caps[@]}"; do
    case "$cap" in
    *[!0-9]*) die "cap '$cap' is not a number" ;;
    esac
done

adb get-state >/dev/null 2>&1 || die "no device or emulator attached (adb get-state failed)"
adb shell pm path "$pkg" >/dev/null 2>&1 || die "$pkg is not installed; run \`just android install\`"
adb shell run-as "$pkg" true >/dev/null 2>&1 || die "$pkg is not debuggable (run-as failed)"
[ -f "android/models/$fixture" ] || die "missing android/models/$fixture; run \`just android samples\`"
[ -f "$turns" ] || die "missing $turns; run \`just android samples\`"
if [ -n "$bundle" ]; then
    grep -q "^\[diarization $bundle\]$" "$catalog" || die "the catalog carries no diarization bundle '$bundle'"
else
    bundle=$(awk '/^\[/{id=""} /^\[diarization /{id=$2; sub(/\]$/,"",id)} /^default true$/ && id!=""{print id; exit}' "$catalog")
    [ -n "$bundle" ] || bundle=$(sed -n 's/^\[diarization \(.*\)\]$/\1/p' "$catalog" | head -n 1)
    [ -n "$bundle" ] || die "the catalog carries no diarization bundle"
fi
echo "bundle: $bundle"
if ! adb shell ls "$dest/models/$bundle" 2>/dev/null | grep -q '\.onnx'; then
    die "the diarization bundle is not on the device; run \`just android model $bundle\` and \`just android push-models\`"
fi
adb push "android/models/$fixture" "$dest/" >/dev/null

logfile=$(mktemp)
orig=$(mktemp)
have_orig=
if adb exec-out run-as "$pkg" cat shared_prefs/blustroke.xml >"$orig" 2>/dev/null && [ -s "$orig" ]; then
    have_orig=1
fi

cleanup() {
    adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
    if [ -n "$have_orig" ]; then
        adb shell run-as "$pkg" tee shared_prefs/blustroke.xml <"$orig" >/dev/null 2>&1 || true
    fi
    rm -f "$logfile" "$orig"
}
trap cleanup EXIT

# Overwrite the four keys the probe reads, keeping the user's other prefs.
seed_prefs() { # $1 enabled (true/false), $2 cap, $3 bundle
    adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
    local patched
    patched=$(mktemp)
    prefs_pull "$pkg" "$patched" || true
    prefs_seed "$pkg" "$patched" \
        pairing_shown=true \
        "diarization_enabled=$1" \
        "diarization_speakers=$2" \
        "diarization_bundle=$3" \
        diarization_live=true \
        ${model:+active_model=$model}
    rm -f "$patched"
}

# Launch the headless WAV probe over the fixture and wait for its final line.
run_probe() { # $1 enabled, $2 cap
    seed_prefs "$1" "$2" "$bundle"
    adb logcat -c
    adb shell am start -W -n "$pkg/.MainActivity" \
        --ez autorun true --es wavfile "$fixture" >/dev/null
    local waited=0
    while [ "$waited" -lt "$timeout_s" ]; do
        adb logcat -d -s BlustrokeProbe:I >"$logfile"
        if grep -q 'RTF(wall/audio)\|offline audio' "$logfile"; then
            return 0
        fi
        sleep 2
        waited=$((waited + 2))
    done
    return 1
}

# Print the diarization numbers for one run and score the labels against the
# fixture's turn table. $1 log, $2 cap, $3 streaming-only peak RSS MB.
report() {
    python3 - "$1" "$turns" "$2" "$3" <<'PY'
import itertools
import re
import sys

log_path, turns_path, cap, baseline = sys.argv[1], sys.argv[2], sys.argv[3], float(sys.argv[4])
lines = open(log_path, encoding="utf-8", errors="replace").read().splitlines()

segments = []
for line in lines:
    match = re.search(r"diarization: ([0-9.]+)s wall ([0-9]+)ms \(RTF ([0-9.]+)\)", line)
    if match:
        segments.append((float(match.group(1)), int(match.group(2))))

# The offline engine logs one decode per unit, and its final line carries the
# run's wall time, backlog and peak; the same label lines score the same way.
offline = None
for line in lines:
    match = re.search(
        r"offline audio ([0-9.]+)s wall ([0-9.]+)s RTF\(decode\) ([0-9.]+) "
        r"max backlog ([0-9.]+)s peakRSS ([0-9.]+)MB",
        line,
    )
    if match:
        offline = [float(group) for group in match.groups()]
decodes = []
for line in lines:
    match = re.search(r"offline decode: ([0-9.]+)s in ([0-9]+)ms", line)
    if match:
        decodes.append((float(match.group(1)), int(match.group(2))))

words = []
for line in lines:
    if "diarization labels: " not in line:
        continue
    for token in line.split("diarization labels: ", 1)[1].split():
        match = re.match(r"^(.*):(\d+|-)(?:@([0-9.]+)-([0-9.]+))?$", token)
        if not match:
            continue
        speaker = None if match.group(2) == "-" else int(match.group(2))
        words.append((speaker, float(match.group(3) or 0.0), float(match.group(4) or 0.0)))

turns = []
with open(turns_path, encoding="utf-8") as handle:
    for line in handle:
        parts = line.split()
        if len(parts) == 3:
            turns.append((float(parts[0]), float(parts[1]), int(parts[2])))

peak = 0.0
for line in lines:
    match = re.search(r"RTF\(wall/audio\) [0-9.]+ \([0-9.]+x realtime\) peakRSS ([0-9.]+)MB", line)
    if match:
        peak = float(match.group(1))

if not segments and offline is None:
    print(f"cap {cap}: no diarization segment lines; the probe never diarized")
    sys.exit(1)
if not words:
    print(f"cap {cap}: no labelled words; the probe diarized but the transcript was empty")
    sys.exit(1)

if offline is not None:
    audio, wall, rtf, backlog, peak = offline
    latencies = [ms for _, ms in decodes]
else:
    audio = sum(seconds for seconds, _ in segments)
    wall = sum(ms for _, ms in segments) / 1000.0
    latencies = [ms for _, ms in segments]
    rtf = wall / audio if audio else 0.0
    backlog = 0.0


def score(items):
    """Best mapping of the probe's speaker ids to the fixture turns' for
    (speaker, start, end) items. A word/window in a silence gap is unscoreable
    and dropped. The book numbers voices in the order it meets them, which need
    not match the fixture's, so try every assignment."""
    expected = []
    for _, start, end in items:
        best, best_overlap = None, 0.0
        for turn_start, turn_end, speaker in turns:
            overlap = max(0.0, min(end, turn_end) - max(start, turn_start))
            if overlap > best_overlap:
                best, best_overlap = speaker, overlap
        expected.append(best)
    observed_ids = sorted({speaker for speaker, _, _ in items if speaker is not None})
    expected_ids = sorted({speaker for speaker in expected if speaker is not None})
    mapping = dict(zip(observed_ids, expected_ids))
    if len(observed_ids) <= 4 and len(observed_ids) == len(expected_ids):
        best_score = -1
        for order in itertools.permutations(expected_ids):
            candidate = dict(zip(observed_ids, order))
            hits = sum(
                1
                for (speaker, _, _), want in zip(items, expected)
                if want is not None and candidate.get(speaker) == want
            )
            if hits > best_score:
                best_score, mapping = hits, candidate
    scored = [(speaker, want) for (speaker, _, _), want in zip(items, expected) if want is not None]
    matched = sum(1 for speaker, want in scored if mapping.get(speaker) == want)
    return matched, len(scored), observed_ids, mapping


matched, total, observed_ids, mapping = score(words)
accuracy = matched / total if total else 0.0

span = f"{min(latencies)}-{max(latencies)}ms" if latencies else "-"
if offline is not None:
    print(
        f"cap {cap}: {len(decodes)} decode(s), audio {audio:.2f}s, decode wall {wall:.2f}s, "
        f"RTF {rtf:.3f}, latency {span}, max backlog {backlog:.1f}s"
    )
else:
    print(
        f"cap {cap}: {len(segments)} segment(s), audio {audio:.2f}s, diarization wall {wall:.2f}s, "
        f"RTF {rtf:.3f}, latency {span}"
    )
print(f"cap {cap}: peak RSS {peak:.0f} MB (streaming-only {baseline:.0f} MB, bundle +{peak - baseline:.0f} MB)")
print(
    f"cap {cap}: speaker accuracy {matched}/{total} words ({accuracy * 100:.1f}%), "
    f"observed ids {observed_ids} -> fixture ids {[mapping.get(i, '-') for i in observed_ids]}"
)

# The live layer's windows are pseudo-words over the window's span, so they
# score against the same turn table.
live = []
live_rtf = None
for line in lines:
    match = re.search(r"diarization live: ([0-9.]+)s wall [0-9]+ms speaker (\d+|-)", line)
    if match:
        speaker = None if match.group(2) == "-" else int(match.group(2))
        start = float(match.group(1))
        live.append((speaker, start, start + 1.5))
    match = re.search(r"diarization live: [0-9]+ window\(s\), audio [0-9.]+s, wall [0-9.]+s, RTF ([0-9.]+)", line)
    if match:
        live_rtf = float(match.group(1))

if live:
    lmatched, ltotal, lobs, lmapping = score(live)
    lacc = lmatched / ltotal if ltotal else 0.0
    rtf_text = f"RTF {live_rtf:.3f}, " if live_rtf is not None else ""
    print(
        f"cap {cap}: live {len(live)} window(s), {rtf_text}"
        f"speaker accuracy {lmatched}/{ltotal} ({lacc * 100:.1f}%), "
        f"observed ids {lobs} -> fixture ids {[lmapping.get(i, '-') for i in lobs]}"
    )
else:
    print(f"cap {cap}: no live window lines; the live layer did not run")
PY
}

# The streaming-only baseline: the same fixture and session, no diarizer.
awake_hold
awake_wait
run_probe false 0 || die "the streaming-only probe did not finish within ${timeout_s}s"
baseline=$(grep -o 'peakRSS [0-9]*MB' "$logfile" | tail -n 1 | grep -o '[0-9]*')
[ -n "$baseline" ] || die "the streaming-only probe logged no peak RSS"
echo "streaming-only: peak RSS ${baseline} MB"

for cap in "${caps[@]}"; do
    run_probe true "$cap" || die "the cap $cap probe did not finish within ${timeout_s}s"
    grep -o 'diarization: .*' "$logfile" | sed 's/^/  /' || true
    report "$logfile" "$cap" "$baseline" || die "cap $cap produced no scorable diarization"
done
