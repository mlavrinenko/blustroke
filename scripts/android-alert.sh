#!/usr/bin/env bash
# Wake the phone, buzz it twice and post a heads-up so a human is at hand to
# approve the install that follows.
set -uo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

message=${1:-Approve the app install on the phone}

adb shell input keyevent KEYCODE_WAKEUP
adb shell cmd vibrator vibrate 400 || true
sleep 1
adb shell cmd vibrator vibrate 400 || true
adb shell cmd notification post -t blustroke blustroke "$message" || true
