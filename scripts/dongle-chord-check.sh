#!/usr/bin/env bash
#
# `just dongle chord-check` — prove the host receives chord modifiers end to
# end: grab the dongle's keyboard node, send right-Alt+Q, Gui+Space and the
# modifier-only Alt+Shift through the CLI, and fail unless the kernel events
# arrive. Needs `just dongle bond` and a free dongle (a connected phone stops
# it advertising).
set -euo pipefail

dev=$(ls /dev/input/by-id/usb-blustroke*event-kbd 2>/dev/null | head -1)
if [ -z "$dev" ]; then
    echo 'no dongle keyboard node; is the USB dongle plugged in?'
    exit 1
fi
log=$(mktemp)
trap 'rm -f "$log"' EXIT
nix shell nixpkgs#evtest -c timeout 25 evtest --grab "$dev" >"$log" 2>&1 &
grab=$!
sleep 3
cargo run --quiet --bin blustroke -- chord ralt q
cargo run --quiet --bin blustroke -- chord gui space
cargo run --quiet --bin blustroke -- chord alt,shift none
sleep 2
kill "$grab" 2>/dev/null || true
wait "$grab" 2>/dev/null || true
for want in '100 RIGHTALT' '16 Q' '125 LEFTMETA' '57 SPACE' '56 LEFTALT' '42 LEFTSHIFT'; do
    code=${want% *}
    name=${want#* }
    if ! grep -q "code $code (KEY_$name), value 1" "$log"; then
        echo "missing $name (code $code):"
        cat "$log"
        exit 1
    fi
done
echo 'right-Alt+Q, Gui+Space and Alt+Shift reached the host'
