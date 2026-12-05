#!/usr/bin/env bash
#
# Source-only helper (also a small CLI) that resolves which device adb talks
# to. `adb` honours ANDROID_SERIAL, so sourcing this exports it and every bare
# `adb` call in the caller already targets one device; the Justfile recipes,
# which cannot export from a subprocess, call `scripts/android-device.sh adb`.
#
# Resolution: ANDROID_SERIAL when it is set and attached, else the single
# attached device, else a failure that lists what is attached. A phone and an
# emulator at once is the case this exists for: the phone must never be the
# implicit target of a tap, an install or a probe.
#
# Usage: . scripts/android-device.sh
#   device_resolve          export ANDROID_SERIAL; fails when ambiguous
#   scripts/android-device.sh --serial
#   scripts/android-device.sh adb ARGS...
#
# `scripts/android-screens.sh` does not source this: it starts and stops its
# own emulator and picks the serial from the port it chose.
set -uo pipefail

# The serials adb reports as ready. `offline` and `unauthorized` entries are
# not usable and are left out, so a half-connected phone cannot win the
# single-device case.
device_attached() {
    adb devices 2>/dev/null | awk 'NR > 1 && $2 == "device" { print $1 }'
}

device_resolve() {
    local serial
    local -a attached
    mapfile -t attached < <(device_attached)
    if [ -n "${ANDROID_SERIAL:-}" ]; then
        for serial in "${attached[@]}"; do
            if [ "$serial" = "$ANDROID_SERIAL" ]; then
                return 0
            fi
        done
        echo "android-device: ANDROID_SERIAL=$ANDROID_SERIAL is not attached" >&2
        device_list >&2
        return 1
    fi
    case ${#attached[@]} in
    0)
        echo "android-device: no device attached" >&2
        return 1
        ;;
    1)
        export ANDROID_SERIAL=${attached[0]}
        ;;
    *)
        echo "android-device: ${#attached[@]} devices attached; set ANDROID_SERIAL to one of:" >&2
        device_list >&2
        return 1
        ;;
    esac
}

device_list() {
    local serial
    local -a attached
    mapfile -t attached < <(device_attached)
    for serial in "${attached[@]}"; do
        printf '  %s\n' "$serial"
    done
}

if [ "${BASH_SOURCE[0]}" = "$0" ]; then
    set -euo pipefail
    case "${1:-}" in
    --serial)
        device_resolve
        printf '%s\n' "$ANDROID_SERIAL"
        ;;
    adb)
        shift
        device_resolve
        exec adb -s "$ANDROID_SERIAL" "$@"
        ;;
    *)
        echo "usage: scripts/android-device.sh --serial | adb ARGS..." >&2
        exit 2
        ;;
    esac
else
    # Sourcing is the opt-in: a script that does not need a device does not
    # source this, and one that does gets a resolved serial before its first
    # adb call.
    device_resolve
fi
