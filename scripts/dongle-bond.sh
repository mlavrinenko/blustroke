#!/usr/bin/env bash
#
# `just dongle-bond` — bond this host to the dongle. The dongle keeps one bond
# and is only bondable while SW1 is held, so this discovers the address (or
# takes $DONGLE_ADDR, e.g. from the gitignored .env), waits for you to hold
# the button, then pairs. Pairing evicts the phone's bond: re-pair the phone
# afterwards.
set -euo pipefail

addr="${DONGLE_ADDR:-}"
if [ -z "$addr" ]; then
    timeout 15 bluetoothctl --timeout 12 scan on >/dev/null 2>&1 || true
    addr=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
fi
if [ -z "$addr" ]; then
    echo 'no blustroke device seen; disconnect the phone so the dongle advertises'
    exit 1
fi
echo "hold SW1 on the dongle, then press Enter here (keep holding through pairing)"
read -r _
timeout 30 bluetoothctl pair "$addr"
if ! bluetoothctl info "$addr" 2>/dev/null | grep -q 'Bonded: yes'; then
    echo "not bonded; hold SW1 through the whole pairing and try again"
    exit 1
fi
echo "bonded: $addr (re-pair the phone when done)"
