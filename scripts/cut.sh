#!/usr/bin/env bash
#
# `just dongle cut [SNAPSHOT...]` — type the snapshots, then cut the BLE link
# mid-typing to exercise the firmware's release-all. Focus the editor during
# the pause; the cut happens CUT_DELAY seconds after the link comes up, so
# `CUT_PAUSE=3 CUT_DELAY=1 just dongle cut "…"`. The CLI's error on the dropped link
# is expected; check the editor for a repeating character or a stuck modifier
# afterwards.
set -uo pipefail

pause=${CUT_PAUSE:-3}
delay=${CUT_DELAY:-0.5}
mac=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
[ -n "$mac" ] || { echo "no blustroke device known to bluetoothd" >&2; exit 1; }
echo "dongle: $mac, cut ${delay}s after the link comes up"
sleep "$pause"
cargo run -q -- type "$@" &
cli=$!
connected=no
for _ in $(seq 1 50); do
    if bluetoothctl info "$mac" 2>/dev/null | grep -q 'Connected: yes'; then
        connected=yes
        break
    fi
    kill -0 "$cli" 2>/dev/null || break
    sleep 0.2
done
[ "$connected" = yes ] || echo "warning: never saw the link come up" >&2
sleep "$delay"
bluetoothctl disconnect "$mac" || true
wait "$cli" || true
echo "link $mac cut; check the editor for a stuck key"
