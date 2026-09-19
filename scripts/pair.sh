#!/usr/bin/env bash
#
# `just dongle pair [MAC]` — pair a fresh dongle. Bonding is only possible while SW1
# is held, so this connects first, waits for the button, then asks BlueZ to
# pair. btleplug has no Linux pairing API, so the CLI cannot do this itself.
set -euo pipefail

mac=$1
if [ -z "$mac" ]; then
    mac=$(bluetoothctl --timeout 10 scan on 2>/dev/null \
        | sed 's/\x1b\[[0-9;]*m//g' \
        | grep -oE '([0-9A-F]{2}:){5}[0-9A-F]{2} blustroke' \
        | head -1 | cut -d' ' -f1)
fi
[ -n "$mac" ] || { echo "no blustroke dongle found advertising" >&2; exit 1; }
echo "dongle: $mac"
bluetoothctl connect "$mac" || true
read -rp "Hold SW1 until the window LED lights, then press Enter... " _
bluetoothctl pair "$mac"
bluetoothctl info "$mac" | grep -E 'Paired|Bonded' || true
bluetoothctl disconnect "$mac" || true
