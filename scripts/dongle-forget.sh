#!/usr/bin/env bash
# `just dongle forget` — remove this host's bond to the dongle.
set -euo pipefail

mac=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
if [ -z "$mac" ]; then
    echo 'no blustroke entry on this host'
    exit 0
fi
bluetoothctl remove "$mac"
echo "removed $mac"
