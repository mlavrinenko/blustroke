# The phone on the desk, driven from the shell: tap, long-press, swipe, type,
# screenshot, and read the UI hierarchy. Every recipe talks to the single device
# `adb` reports; coordinates are raw pixels, read from `just device ui`.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true

# Modules run in their own directory by default; these recipes need the repo
# root for `var/`, `android/` and `scripts/`.
set working-directory := '..'

pkg := "com.blustroke.app"
activity := "com.blustroke.app/.MainActivity"
screens := "var/screens"

[doc("Show the attached devices and whether each is authorized.")]
devices:
    adb devices -l

[doc("Restart adbd listening over Wi-Fi and connect.")]
net-up:
    scripts/device-net.sh up

[doc("Close the Wi-Fi listener, restarting adbd on USB, and end the session's screen hold.")]
net-down:
    scripts/android-awake.sh release
    scripts/device-net.sh down

[doc("Compare streaming engines on synthetic WAVs with the installed app; leave preferences alone.")]
speech-probe: await-unlock
    scripts/android-tinyasr-probe.sh device

[doc("Start the app.")]
start:
    adb shell am start -n {{ activity }}

[doc("Force-stop the app.")]
stop:
    adb shell am force-stop {{ pkg }}

[doc("Tap at X Y.")]
click x y:
    scripts/android-awake.sh wait
    adb shell input tap {{ x }} {{ y }}

# 800 ms is past Compose's 500 ms long-press timeout.
[doc("Press and hold at X Y for DURATION ms.")]
long-press x y duration='800':
    scripts/android-awake.sh wait
    adb shell input swipe {{ x }} {{ y }} {{ x }} {{ y }} {{ duration }}

[doc("Swipe from X1 Y1 to X2 Y2 over DURATION ms.")]
swipe x1 y1 x2 y2 duration='300':
    scripts/android-awake.sh wait
    adb shell input swipe {{ x1 }} {{ y1 }} {{ x2 }} {{ y2 }} {{ duration }}

# `input text` has no space key: spell a space `%s`.
[doc("Type CONTENT into the focused field.")]
text content:
    scripts/android-awake.sh wait
    adb shell input text '{{ content }}'

[doc("Send a key event, e.g. `just device key BACK`.")]
key name:
    scripts/android-awake.sh wait
    adb shell input keyevent KEYCODE_{{ name }}

[doc("Wake the screen.")]
wake:
    adb shell input keyevent KEYCODE_WAKEUP

[doc("Keep the screen on for MINUTES; idempotent, so one call covers a session.")]
stay-awake minutes='30':
    scripts/android-awake.sh hold {{ minutes }}

[doc("Restore the screen timeout the session's hold replaced.")]
sleep-again:
    scripts/android-awake.sh release

[doc("Wait for the phone to be unlocked, buzzing it first so a human notices.")]
await-unlock timeout='120':
    scripts/android-awake.sh wait {{ timeout }}

[doc("Save a screenshot to var/screens/NAME.png.")]
screenshot name='screen':
    mkdir -p {{ screens }}
    adb exec-out screencap -p > {{ screens }}/{{ name }}.png

[doc("Dump the UI hierarchy and print every labelled node.")]
ui:
    python3 scripts/device-ui.py dump

[doc("Print the nodes whose text or content description contains NEEDLE.")]
find needle:
    python3 scripts/device-ui.py find '{{ needle }}'

[doc("Dump the UI, find the first node matching NEEDLE, and tap its centre.")]
tap-text needle:
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py tap-text '{{ needle }}'

[doc("Hold the first node matching NEEDLE for DURATION ms.")]
long-press-text needle duration='800':
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py long-press-text '{{ needle }}' {{ duration }}

[doc("Poll the hierarchy until a node matching NEEDLE appears, up to TIMEOUT seconds.")]
wait-text needle timeout='15':
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py wait-text '{{ needle }}' {{ timeout }}

[doc("Tap the text field matching NEEDLE, then type CONTENT into it.")]
fill needle content:
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py fill '{{ needle }}' '{{ content }}'

[doc("Seed android/fixtures/devices.txt into the app's store.")]
fixtures:
    scripts/android-device-fixtures.sh
