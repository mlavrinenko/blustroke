#!/usr/bin/env bash
#
# `just android separator-probe` — measure the overlapped-speech separator
# end to end on the attached phone. It pushes the synthetic overlap fixture
# (`sample-overlap.wav`: the man's sentence from zero, the woman's starting
# two seconds before it ends), seeds the diarization and separator
# preferences, drives the app's WAV probe and scores the logged word labels
# against the fixture's `.texts` table: a word inside an overlap belongs to
# the source whose text carries it, which the turn table alone cannot say.
#
# Needs `just android install` (which builds the separator shim), the
# diarization bundle and the separator model on the device:
#   just android model <bundle-id> sepformer-wsj02mix-int8
#   just android push-models
# and the fixture on the host (`just android samples`). The user's
# preferences are restored on exit and the screen is held on for the run.
#
# Usage: scripts/android-separator-probe.sh [BUNDLE] [CAP]
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

repo=$(git rev-parse --show-toplevel)
cd "$repo"
. scripts/android-prefs.sh
. scripts/android-awake.sh

pkg=com.blustroke.app
fixture=sample-overlap.wav
turns="android/models/sample-overlap.turns"
texts="android/models/sample-overlap.texts"
catalog=android/app/src/main/assets/model-catalog.txt
dest=/sdcard/Android/data/$pkg/files
separator=sepformer-wsj02mix-int8
timeout_s=300

case "${1:-}" in
-h | --help)
    echo "usage: scripts/android-separator-probe.sh [BUNDLE] [CAP]" >&2
    exit 0
    ;;
esac

bundle=${1:-}
cap=${2:-8}
case "$cap" in
*[!0-9]*) echo "android-separator-probe: cap '$cap' is not a number" >&2; exit 1 ;;
esac

die() {
    echo "android-separator-probe: $*" >&2
    exit 1
}

adb get-state >/dev/null 2>&1 || die "no device or emulator attached (adb get-state failed)"
adb shell pm path "$pkg" >/dev/null 2>&1 || die "$pkg is not installed; run \`just android install\`"
adb shell run-as "$pkg" true >/dev/null 2>&1 || die "$pkg is not debuggable (run-as failed)"
[ -f "android/models/$fixture" ] || die "missing android/models/$fixture; run \`just android samples\`"
[ -f "$turns" ] || die "missing $turns; run \`just android samples\`"
[ -f "$texts" ] || die "missing $texts; run \`just android samples\`"

if [ -n "$bundle" ]; then
    grep -q "^\[diarization $bundle\]$" "$catalog" || die "the catalog carries no diarization bundle '$bundle'"
else
    bundle=$(awk '/^\[/{id=""} /^\[diarization /{id=$2; sub(/\]$/,"",id)} /^default true$/ && id!=""{print id; exit}' "$catalog")
    bundle=${bundle:-$(sed -n 's/^\[diarization \(.*\)\]$/\1/p' "$catalog" | head -n 1)}
    [ -n "$bundle" ] || die "the catalog carries no diarization bundle"
fi
grep -q "^\[separator $separator\]$" "$catalog" || die "the catalog carries no separator '$separator'"
default_model=$(awk '/^\[/{id=""} /^\[model /{id=$2; sub(/\]$/,"",id)} /^default true$/ && id!=""{print id; exit}' "$catalog")
[ -n "$default_model" ] || die "the catalog carries no default model"
echo "bundle: $bundle, cap: $cap, separator: $separator, model: $default_model"

for target in "$bundle" "$separator" "$default_model"; do
    if ! adb shell ls "$dest/models/$target" 2>/dev/null | grep -q '\.onnx'; then
        die "$target is not on the device; run \`just android model $target\` and \`just android push-models\`"
    fi
done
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

awake_wait 120
awake_hold 30

# Overwrite the keys the probe reads, keeping the user's other prefs. The
# live layer is off so the run measures the segment pass alone.
seed_prefs() {
    adb shell am force-stop "$pkg" >/dev/null 2>&1 || true
    local patched
    patched=$(mktemp)
    prefs_pull "$pkg" "$patched" || true
    prefs_seed "$pkg" "$patched" \
        pairing_shown=true \
        "active_model=$default_model" \
        diarization_enabled=true \
        "diarization_speakers=$cap" \
        "diarization_bundle=$bundle" \
        diarization_live=false \
        diarization_separate=true
    rm -f "$patched"
}

seed_prefs
adb logcat -c
adb shell am start -W -n "$pkg/.MainActivity" \
    --ez autorun true --es wavfile "$fixture" >/dev/null
waited=0
while [ "$waited" -lt "$timeout_s" ]; do
    adb logcat -d -s BlustrokeProbe:I >"$logfile"
    if grep -q 'RTF(wall/audio)' "$logfile"; then
        break
    fi
    sleep 2
    waited=$((waited + 2))
done
if ! grep -q 'RTF(wall/audio)' "$logfile"; then
    die "the probe did not finish in ${timeout_s}s"
fi

python3 - "$logfile" "$texts" "$cap" <<'PY'
import itertools
import re
import sys

log_path, texts_path, cap = sys.argv[1:4]
lines = open(log_path, encoding="utf-8", errors="replace").read().splitlines()

segments = []
for line in lines:
    match = re.search(r"diarization: ([0-9.]+)s wall ([0-9]+)ms \(RTF ([0-9.]+)\)", line)
    if match:
        segments.append((float(match.group(1)), int(match.group(2))))

patches = []
for line in lines:
    match = re.search(r"diarization: separated ([0-9.]+)s at ([0-9.]+)s in ([0-9]+)ms", line)
    if match:
        start = float(match.group(2))
        patches.append((start, start + float(match.group(1))))

words = []
for line in lines:
    if "diarization labels: " not in line:
        continue
    for token in line.split("diarization labels: ", 1)[1].split():
        match = re.match(r"^(.*):(\d+|-)(?:@([0-9.]+)-([0-9.]+))?$", token)
        if not match:
            continue
        speaker = None if match.group(2) == "-" else int(match.group(2))
        words.append((match.group(1), speaker, float(match.group(3) or 0.0), float(match.group(4) or 0.0)))

peak = 0.0
for line in lines:
    match = re.search(r"RTF\(wall/audio\) [0-9.]+ \([0-9.]+x realtime\) peakRSS ([0-9.]+)MB", line)
    if match:
        peak = float(match.group(1))

if not segments:
    print(f"cap {cap}: no diarization segment lines; the probe never diarized")
    sys.exit(1)
if not words:
    print(f"cap {cap}: no labelled words; the probe diarized but the transcript was empty")
    sys.exit(1)

audio = sum(seconds for seconds, _ in segments)
wall = sum(ms for _, ms in segments) / 1000.0
latencies = [ms for _, ms in segments]
rtf = wall / audio if audio else 0.0


def tokens(text):
    return set(re.findall(r"[a-z0-9']+", text.lower()))


sources = []
with open(texts_path, encoding="utf-8") as handle:
    for line in handle:
        parts = line.split(maxsplit=3)
        if len(parts) == 4:
            sources.append((float(parts[0]), float(parts[1]), int(parts[2]), tokens(parts[3])))


def expected_speaker(text, start, end):
    """The fixture speaker whose source text carries the word, or None when
    the word sits outside every source or in both (an ambiguous token)."""
    covering = [source for source in sources if start < source[1] and end > source[0]]
    matched = [source for source in covering if text.lower() in source[3]]
    return matched[0][2] if len(matched) == 1 else None


def score(items):
    """Best mapping of the probe's speaker ids to the fixture's, over the
    items whose word matches exactly one source."""
    wanted = [expected_speaker(text, start, end) for text, _, start, end in items]
    observed_ids = sorted({speaker for _, speaker, _, _ in items if speaker is not None})
    expected_ids = sorted({speaker for speaker in wanted if speaker is not None})
    mapping = dict(zip(observed_ids, expected_ids))
    if len(observed_ids) <= 4 and len(observed_ids) == len(expected_ids):
        best = -1
        for order in itertools.permutations(expected_ids):
            candidate = dict(zip(observed_ids, order))
            hits = sum(
                1
                for (_, speaker, _, _), want in zip(items, wanted)
                if want is not None and candidate.get(speaker) == want
            )
            if hits > best:
                best, mapping = hits, candidate
    scored = [(speaker, want) for (_, speaker, _, _), want in zip(items, wanted) if want is not None]
    matched = sum(1 for speaker, want in scored if mapping.get(speaker) == want)
    return matched, len(scored), mapping


def in_patch(start, end):
    return any(start < patch_end and end > patch_start for patch_start, patch_end in patches)


matched, total, mapping = score(words)
inside = [word for word in words if in_patch(word[2], word[3])]
in_matched, in_total, in_mapping = score(inside)

print(
    f"cap {cap}: {len(segments)} segment(s), audio {audio:.2f}s, diarization wall {wall:.2f}s, "
    f"RTF {rtf:.3f}, latency {min(latencies)}-{max(latencies)}ms"
)
print(f"cap {cap}: peak RSS {peak:.0f} MB")
print(
    f"cap {cap}: {len(patches)} separated patch(es), "
    f"{sum(end - start for start, end in patches):.2f}s of audio"
)
print(
    f"cap {cap}: speaker accuracy {matched}/{total} words "
    f"({100.0 * matched / total if total else 0:.1f}%), observed ids {sorted(mapping)} -> {[mapping[i] for i in sorted(mapping)]}"
)
print(
    f"cap {cap}: inside patches {in_matched}/{in_total} words "
    f"({100.0 * in_matched / in_total if in_total else 0:.1f}%), "
    f"observed ids {sorted(in_mapping)} -> {[in_mapping[i] for i in sorted(in_mapping)]}"
)
PY

# The full probe log is review evidence: the labels, the patch spans and the
# stream similarities live there.
mkdir -p var
cp "$logfile" var/separator-probe.log
echo "android-separator-probe: log in var/separator-probe.log"
