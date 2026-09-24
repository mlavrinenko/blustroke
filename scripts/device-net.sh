#!/usr/bin/env bash
#
# `just device net-up` / `net-down` — move the phone's adbd between the Wi-Fi
# listener and USB. `net-up` needs the USB link once: it reads the phone's
# wlan0 address off that link (or takes $BLUSTROKE_DEVICE_IP from the
# gitignored .env), restarts adbd in TCP mode and connects. `net-down` puts
# adbd back on USB, which closes the listener. After `net-up` the phone can be
# unplugged and `just device ...` keeps working; after `net-down` it is
# USB-only until the next `net-up`.
set -euo pipefail

# A machine-local .env (gitignored) can carry the address override; an
# already-exported variable wins over the file, matching scripts/say.sh.
repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
if [ -f "$repo/.env" ]; then
    while IFS='=' read -r key value; do
        case "$key" in
        '' | '#'*) continue ;;
        esac
        if [ -z "${!key:-}" ]; then
            export "$key=$value"
        fi
    done <"$repo/.env"
fi

port="${BLUSTROKE_DEVICE_PORT:-5555}"
ip="${BLUSTROKE_DEVICE_IP:-}"

case "${1:-}" in
up)
    # Only USB can restart adbd in TCP mode; with it attached, discover the
    # address from the phone itself.
    if ! adb -d get-state >/dev/null 2>&1; then
        if [ -z "$ip" ]; then
            echo "device-net: no USB device and BLUSTROKE_DEVICE_IP unset" >&2
            echo "device-net: plug the USB cable in once to open the Wi-Fi listener" >&2
            exit 1
        fi
        # An address alone can only reconnect a listener that is still open
        # (e.g. after a host reboot); `net-down` and phone reboots close it.
        if adb connect "$ip:$port"; then
            exit 0
        fi
        echo "device-net: $ip:$port is not listening; only the USB cable reopens it" >&2
        exit 1
    fi
    if [ -z "$ip" ]; then
        ip=$(adb -d shell ip -4 addr show wlan0 2>/dev/null \
            | awk '/inet /{sub(/\/.*/, "", $2); print $2; exit}')
    fi
    if [ -z "$ip" ]; then
        echo "device-net: no wlan0 address on the USB link; set BLUSTROKE_DEVICE_IP in .env" >&2
        exit 1
    fi
    adb -d tcpip "$port"
    adb connect "$ip:$port"
    echo "adb over Wi-Fi: $ip:$port (unplug when you like; 'just device net-down' returns to USB)"
    ;;
down)
    # Talk to the network transport so an attached USB link does not make the
    # command ambiguous; `usb:` restarts adbd USB-only and closes the listener.
    adb -e usb 2>/dev/null || adb usb
    echo "adbd back on USB; the Wi-Fi listener is closed"
    adb -d get-state >/dev/null 2>&1 \
        || echo "device-net: no USB attached — plug the cable in and 'just device net-up' to reopen Wi-Fi" >&2
    ;;
*)
    echo "usage: device-net.sh up|down" >&2
    exit 2
    ;;
esac
