#!/usr/bin/env bash
#
# `just dongle-scan` — scan from this host and say whether the dongle
# advertises. Only meaningful while no phone is connected: a connected
# peripheral stops advertising, so a working dongle linked to the app is
# invisible here. A stale host bond can hide it too; `just dongle-forget`
# clears that. If nothing is connected and this still sees nothing, the dongle
# is not advertising — busy, hung or out of range — and it is not a phone
# problem.
set -euo pipefail

out=$(bluetoothctl --timeout 10 scan on 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' || true)
if line=$(grep -i blustroke <<<"$out" | head -1) && [ -n "$line" ]; then
    echo "advertising: $line"
else
    seen=$(grep -c 'NEW.*Device' <<<"$out" || true)
    echo "blustroke not seen in a 10s scan (devices seen: $seen)"
    echo "if a phone is linked it will not advertise; if not, try 'just dongle-forget'"
    exit 1
fi
