#!/usr/bin/env bash
#
# Source-only helper (also a small CLI) that keeps the phone's screen on for
# a whole session of phone work, and asks the human to unlock when the
# keyguard is up.
#
# A probe or tap run takes minutes; the phone's 30 s screen-off timeout locks
# it mid-run and the next tap lands on the keyguard. `awake_hold` remembers
# the timeout it replaced in the gitignored `var/device-timeout` and sets a
# long one; calling it again is a no-op for the saved value, so a probe may
# hold on every run without owning the release. `awake_release` puts the
# remembered value back and clears the marker, and `just device sleep-again`
# is its one explicit caller: the hold spans the session, not the probe.
#
# Huawei's power manager hibernates a backgrounded app as soon as the screen
# goes off, so `awake_hold` wakes the screen too, not just extends the
# timeout. `awake_wait` checks the keyguard, buzzes the phone through
# android-alert.sh when it is up, and polls until the human unlocks or the
# wait runs out; asking also starts the hold, so the phone stays unlocked and
# only the first locked operation of a session asks.
#
# Usage: . scripts/android-awake.sh
#   awake_hold [MINUTES]   keep the screen on (default 30); idempotent
#   awake_release          restore the timeout the first hold replaced
#   awake_wait [SECONDS]   buzz and wait for an unlock (default 120)
#
# `scripts/android-awake.sh hold|release|wait [ARG]` runs one directly, which
# is what the `just device` recipes call.
set -uo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

AWAKE_MINUTES=${AWAKE_MINUTES:-30}

# The repo root, so the marker and the alert work no matter where the caller
# cd'd to.
awake_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
awake_marker="$awake_root/var/device-timeout"

# True while the keyguard is up; the Honor reports it as mDreamingLockscreen.
awake_locked() {
    adb shell dumpsys window 2>/dev/null | grep -q "mDreamingLockscreen=true"
}

# Keeps the screen on for MINUTES. The first hold of a session saves the
# timeout it replaces; later holds only re-assert the timeout and wake the
# screen, so the release stays with the session.
awake_hold() { # [minutes]
    local minutes=${1:-$AWAKE_MINUTES}
    mkdir -p "$(dirname "$awake_marker")"
    if [ ! -s "$awake_marker" ]; then
        adb shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r' >"$awake_marker" || true
    fi
    adb shell input keyevent KEYCODE_WAKEUP >/dev/null 2>&1 || true
    adb shell settings put system screen_off_timeout "$((minutes * 60000))" >/dev/null 2>&1 || true
}

# Puts back the timeout the first hold of the session found, and only when it
# read a sane one.
awake_release() {
    local saved=
    if [ -s "$awake_marker" ]; then
        saved=$(cat "$awake_marker")
    fi
    rm -f "$awake_marker"
    case "$saved" in
    '' | null | *[!0-9]*) return 0 ;;
    esac
    adb shell settings put system screen_off_timeout "$saved" >/dev/null 2>&1 || true
}

# Waits for an unlock, buzzing the phone first so the human notices. Asking
# starts the session's hold too: the human is here now, and the hold is what
# keeps the next operation from asking again.
awake_wait() { # [seconds]
    local timeout_s=${1:-120}
    awake_locked || return 0
    awake_hold
    "$awake_root/scripts/android-alert.sh" "Unlock the phone to continue"
    echo "phone is locked: unlock it (it just buzzed)" >&2
    local deadline=$((SECONDS + timeout_s))
    while [ "$SECONDS" -lt "$deadline" ]; do
        if ! awake_locked; then
            echo "unlocked"
            return 0
        fi
        sleep 2
    done
    echo "phone is still locked after ${timeout_s}s" >&2
    return 1
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
    set -euo pipefail
    case "${1:-wait}" in
    hold) awake_hold "${2:-$AWAKE_MINUTES}" ;;
    release) awake_release ;;
    wait) awake_wait "${2:-120}" ;;
    *)
        echo "usage: scripts/android-awake.sh hold [MINUTES] | release | wait [SECONDS]" >&2
        exit 2
        ;;
    esac
fi
