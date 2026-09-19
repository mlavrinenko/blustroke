#!/usr/bin/env bash
#
# `just dongle state` — print the dongle's USB presence and this host's
# Bluetooth view of it.
set -euo pipefail

lsusb | grep -i 4c4b || echo 'no blustroke USB device'
mac=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
if [ -n "$mac" ]; then
    bluetoothctl info "$mac" | grep -iE 'name|paired|bonded|connected' || true
else
    echo 'no host bluetooth entry'
fi
