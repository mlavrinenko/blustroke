#!/usr/bin/env bash
#
# Source-only helper (also a small CLI) that keeps the phone's screen on while
# a script drives it, and asks the human to unlock when the keyguard is up.
#
# A probe or tap run takes minutes; the phone's 30 s screen-off timeout locks
# it mid-run and the next tap lands on the keyguard. `awake_hold` remembers
# the timeout it found and sets a long one; `awake_release` puts the remembered
# value back, so the phone is left as it was. `awake_wait` checks the keyguard,
# buzzes the phone through android-alert.sh when it is up, and polls until the
# human unlocks or the wait runs out.
#
# Usage: . scripts/android-awake.sh
#   awake_hold [MINUTES]   keep the screen on (default 30); remember the old value
#   awake_release          restore the timeout awake_hold replaced
#   awake_wait [SECONDS]   buzz and wait for an unlock (default 120)
#
# `scripts/android-awake.sh wait` runs awake_wait directly, which is what
# `just device await-unlock` calls.
set -uo pipefail

AWAKE_MINUTES=${AWAKE_MINUTES:-30}

awake_saved_timeout=

# The repo root, so the alert works no matter where the caller cd'd to.
awake_root=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)

# True while the keyguard is up; the Honor reports it as mDreamingLockscreen.
awake_locked() {
    adb shell dumpsys window 2>/dev/null | grep -q "mDreamingLockscreen=true"
}

# Keeps the screen on for MINUTES, remembering the timeout it replaces.
awake_hold() { # [minutes]
    local minutes=${1:-$AWAKE_MINUTES}
    awake_saved_timeout=$(adb shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r')
    adb shell settings put system screen_off_timeout "$((minutes * 60000))" >/dev/null 2>&1 || true
}

# Puts back the timeout awake_hold found, and only when it read a sane one.
awake_release() {
    case "${awake_saved_timeout:-}" in
    '' | null | *[!0-9]*) return 0 ;;
    esac
    adb shell settings put system screen_off_timeout "$awake_saved_timeout" >/dev/null 2>&1 || true
    awake_saved_timeout=
}

# Waits for an unlock, buzzing the phone first so the human notices.
awake_wait() { # [seconds]
    local timeout_s=${1:-120}
    awake_locked || return 0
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
    wait) awake_wait "${2:-120}" ;;
    *)
        echo "usage: scripts/android-awake.sh wait [SECONDS]" >&2
        exit 2
        ;;
    esac
fi
