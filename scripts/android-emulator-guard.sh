#!/usr/bin/env bash
#
# `wt` pre-remove guard: refuse to remove a worktree while an emulator is
# running from an AVD inside it.
#
# The state root keeps the AVD out of worktrees, so this should never fire.
# It exists because the failure it catches is silent and unrecoverable: the
# emulator keeps running from deleted files, and the AVD config is gone, so
# the device cannot be restarted. A tripwire is cheaper than rediscovering
# that.
set -euo pipefail

worktree=${1:?usage: android-emulator-guard.sh WORKTREE}
worktree=$(cd "$worktree" && pwd)

for pid in $(pgrep -f 'qemu-system.*-avd' 2>/dev/null || true); do
    for var in ANDROID_AVD_HOME ANDROID_USER_HOME; do
        home=$(tr '\0' '\n' <"/proc/$pid/environ" 2>/dev/null | sed -n "s/^$var=//p" || true)
        case "$home" in
        "$worktree"/*)
            echo "android-emulator-guard: emulator pid $pid runs from $home," >&2
            echo "  which is inside $worktree. Stop it first: adb -s <serial> emu kill" >&2
            exit 1
            ;;
        esac
    done
done
