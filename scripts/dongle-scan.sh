#!/usr/bin/env bash
# `just dongle scan` — scan from this host and say whether the dongle
# advertises.
set -euo pipefail

out=$(bluetoothctl --timeout 10 scan on 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' || true)
if line=$(grep -i blustroke <<<"$out" | head -1) && [ -n "$line" ]; then
    echo "advertising: $line"
else
    seen=$(grep -c 'NEW.*Device' <<<"$out" || true)
    echo "blustroke not seen in a 10s scan (devices seen: $seen)"
    echo "if a phone is linked it will not advertise; if not, try 'just dongle forget'"
    exit 1
fi
