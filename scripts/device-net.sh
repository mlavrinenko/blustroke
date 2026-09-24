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
    # The USB link is only needed to restart adbd in TCP mode; when it is
    # attached, discover the address from the phone itself.
    if adb -d get-state >/dev/null 2>&1; then
        if [ -z "$ip" ]; then
            ip=$(adb -d shell ip -4 addr show wlan0 2>/dev/null \
                | awk '/inet /{sub(/\/.*/, "", $2); print $2; exit}')
        fi
        if [ -z "$ip" ]; then
            echo "device-net: no wlan0 address on the USB link; set BLUSTROKE_DEVICE_IP in .env" >&2
            exit 1
        fi
        adb -d tcpip "$port"
    elif [ -z "$ip" ]; then
        echo "device-net: no USB device and BLUSTROKE_DEVICE_IP unset; plug the USB cable in once" >&2
        exit 1
    fi
    adb connect "$ip:$port"
    echo "adb over Wi-Fi: $ip:$port (unplug when you like; 'just device net-down' returns to USB)"
    ;;
down)
    # Talk to the network transport so an attached USB link does not make the
    # command ambiguous; `usb:` restarts adbd USB-only and closes the listener.
    adb -e usb 2>/dev/null || adb usb
    echo "adbd back on USB; the Wi-Fi listener is closed"
    ;;
*)
    echo "usage: device-net.sh up|down" >&2
    exit 2
    ;;
esac
