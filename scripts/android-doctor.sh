#!/usr/bin/env bash
#
# `just doctor` — check that the dev shell's state root and the attached
# device are what the recipes assume, and say what to do when they are not.
#
# The state root is the one thing a worktree must never own: an AVD, a
# keystore or a 2.7 GB NDK cache that lives in a worktree dies with `just
# land`. This asserts the root resolves to the primary checkout's var/state
# from wherever it runs, which is what makes that class of loss impossible
# rather than merely unlikely.
#
# Not a `just check` arm: it describes the machine, not the tree, so it would
# fail on a checkout with no device and no AVD.
set -euo pipefail

failures=0
fail() {
    printf 'fail  %s\n' "$1"
    failures=$((failures + 1))
}
warn() { printf 'warn  %s\n' "$1"; }
ok() { printf 'ok    %s\n' "$1"; }

primary=$(dirname "$(git rev-parse --path-format=absolute --git-common-dir)")
expected="$primary/var/state"

if [ -z "${BLUSTROKE_STATE:-}" ]; then
    fail "BLUSTROKE_STATE is unset; the dev shell did not load (run: direnv allow)"
elif [ "$BLUSTROKE_STATE" != "$expected" ]; then
    fail "BLUSTROKE_STATE=$BLUSTROKE_STATE, expected $expected"
else
    ok "state root $BLUSTROKE_STATE"
fi

state=${BLUSTROKE_STATE:-$expected}
if [ -d "$state" ] && [ -w "$state" ]; then
    ok "state root is writable"
else
    fail "state root $state is missing or read-only"
fi

if [ -f "$state/android/debug.keystore" ]; then
    ok "debug keystore is shared"
else
    fail "no debug keystore at $state/android/debug.keystore; a build would mint a new identity and the installed app would reject the update"
fi

avds=("$state"/android/avd/*.avd)
if [ -e "${avds[0]}" ]; then
    ok "AVD $(basename "${avds[0]}" .avd) is shared"
else
    warn "no AVD under $state/android/avd; create one with: just android avd"
fi

if serial=$(scripts/android-device.sh --serial 2>/dev/null); then
    ok "device $serial"
else
    warn "no unambiguous device; set ANDROID_SERIAL or attach exactly one"
fi

if [ "$failures" -gt 0 ]; then
    printf '\n%d check(s) failed\n' "$failures" >&2
    exit 1
fi
