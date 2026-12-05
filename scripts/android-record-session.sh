#!/usr/bin/env bash
#
# `just android record-session` — drive one real Listen session on an attached
# phone and leave a recording behind, without guessing when the phone is ready.
# The model load is the slow part, so the script taps Listen, waits for the
# service to log "mic capture started", only then plays the fixture through
# the host speakers, waits for the tail, stops, waits for the service to log
# the recording closed, and prints the store. Playing before that line is what
# clips the start of a session.
#
# The Listen button's coordinates are read once while the screen is idle and
# reused for the stop tap, so the status chip's "Listening" can never be
# mistaken for the button.
#
# A run takes minutes, so the script holds the screen on for the run (putting
# the timeout back on exit) and, when the phone is locked, buzzes it through
# android-alert.sh and waits for the unlock.
#
# Usage: scripts/android-record-session.sh [WAV] [TAIL_SECONDS]
#
# WAV defaults to android/models/sample-two-voices-en-ru.wav (build the
# fixtures with `just android samples`, push them with `just android
# push-models`). TAIL_SECONDS defaults to 3: the pause after playback that lets
# the last endpoint close before the stop tap.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

repo=$(git rev-parse --show-toplevel)
cd "$repo"
. scripts/android-awake.sh

pkg=com.blustroke.app
wav=${1:-android/models/sample-two-voices-en-ru.wav}
tail_s=${2:-3}
listen_timeout=180

if [ ! -f "$wav" ]; then
    echo "no such fixture: $wav (build it with just android samples)" >&2
    exit 1
fi
if ! adb shell run-as "$pkg" true >/dev/null 2>&1; then
    echo "the app is not installed as a debuggable build" >&2
    exit 1
fi

player=$(command -v pw-play || command -v paplay || command -v aplay || command -v ffplay || true)
if [ -z "$player" ]; then
    echo "no host audio player (pw-play, paplay, aplay or ffplay)" >&2
    exit 1
fi

# The centre of the node whose text is exactly Listen; the idle screen has one.
listen_point() {
    just device ui 2>/dev/null | python3 -c '
import re, sys
for line in sys.stdin:
    if "\x27Listen\x27" in line:
        m = re.match(r"\s*(\d+),(\d+)", line)
        if m:
            print(m.group(1), m.group(2))
            break
'
}

echo "starting the app"
awake_hold
awake_wait
just device wake >/dev/null
just device start >/dev/null

point=""
deadline=$((SECONDS + 30))
while [ -z "$point" ]; do
    point=$(listen_point)
    if [ -n "$point" ]; then break; fi
    if [ "$SECONDS" -ge "$deadline" ]; then
        echo "the Dictate screen never showed Listen" >&2
        exit 1
    fi
    sleep 1
done

adb logcat -c
just device click $point >/dev/null

echo "waiting for the phone to capture (the model load can take a while)"
deadline=$((SECONDS + listen_timeout))
until adb logcat -d -s BlustrokeService:I 2>/dev/null | grep -q "mic capture started"; do
    if [ "$SECONDS" -ge "$deadline" ]; then
        echo "the phone never started capturing; see just android logs" >&2
        exit 1
    fi
    sleep 1
done

echo "playing $wav"
case "$player" in
*pw-play) "$player" "$wav" ;;
*ffplay) "$player" -nodisp -autoexit -loglevel error "$wav" ;;
*) "$player" "$wav" ;;
esac
sleep "$tail_s"

just device click $point >/dev/null

deadline=$((SECONDS + 30))
until adb logcat -d -s BlustrokeService:I 2>/dev/null | grep -qE "session: (recorded|recording is off)"; do
    if [ "$SECONDS" -ge "$deadline" ]; then
        echo "the recording did not close; see just android logs" >&2
        exit 1
    fi
    sleep 1
done

if adb logcat -d -s BlustrokeService:I | grep -q "session: recording is off"; then
    echo "recording is off (Settings -> Sessions); nothing was written" >&2
    exit 1
fi

adb logcat -d -s BlustrokeService:I | grep -E "session: (recording|recorded|recording stopped)" || true
echo
scripts/android-sessions.sh
