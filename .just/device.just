# The phone on the desk, driven from the shell: tap, long-press, swipe, type,
# screenshot, and read the UI hierarchy. Every recipe talks to the single
# device `adb` reports, so a second attached device is an adb error rather
# than a wrong tap. `net-up` moves adbd onto the Wi-Fi link so the cable can
# come out, `net-down` puts it back on USB. Coordinates are raw pixels; read
# them from `just device ui`, which prints the tap point for every labelled
# node.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true

# Modules run in their own directory by default; these recipes need the repo
# root for `var/`, `android/` and `scripts/`.
set working-directory := '..'

pkg := "com.blustroke.app"
activity := "com.blustroke.app/.MainActivity"
screens := "var/screens"

# Show the attached devices and whether each is authorized.
devices:
    adb devices -l

# Leave adbd listening on the LAN so the cable can come out. The address is
# read from the USB link, or taken from $BLUSTROKE_DEVICE_IP (e.g. the
# gitignored .env) when the phone's Wi-Fi is off.

# net-up needs the cable once; after it, the phone can be unplugged.

# Restart adbd listening over Wi-Fi and connect.
net-up:
    scripts/device-net.sh up

# net-down leaves the phone USB-only: only the cable reopens Wi-Fi adb.

# Close the Wi-Fi listener, restarting adbd on USB, and let the phone sleep
# again: the Wi-Fi link is the session the screen hold covers.
net-down:
    scripts/android-awake.sh release
    scripts/device-net.sh down

# Start the app.
start:
    adb shell am start -n {{ activity }}

# Force-stop the app.
stop:
    adb shell am force-stop {{ pkg }}

# Tap at X Y.
click x y:
    scripts/android-awake.sh wait
    adb shell input tap {{ x }} {{ y }}

# 800 ms is past Compose's 500 ms long-press timeout.

# Press and hold at X Y for DURATION ms.
long-press x y duration='800':
    scripts/android-awake.sh wait
    adb shell input swipe {{ x }} {{ y }} {{ x }} {{ y }} {{ duration }}

# Swipe from X1 Y1 to X2 Y2 over DURATION ms.
swipe x1 y1 x2 y2 duration='300':
    scripts/android-awake.sh wait
    adb shell input swipe {{ x1 }} {{ y1 }} {{ x2 }} {{ y2 }} {{ duration }}

# `input text` has no space key: spell a space `%s`, e.g.
# `just device text 'hello%sworld'`.

# Type CONTENT into the focused field.
text content:
    scripts/android-awake.sh wait
    adb shell input text '{{ content }}'

# Send a key event, e.g. `just device key BACK`.
key name:
    scripts/android-awake.sh wait
    adb shell input keyevent KEYCODE_{{ name }}

# Wake the screen.
wake:
    adb shell input keyevent KEYCODE_WAKEUP

# The probes re-assert this hold on every run and never release it, so one
# `stay-awake` covers a whole session of phone work and `sleep-again` ends it.

# Keep the screen on for MINUTES; idempotent, so one call covers a session.
stay-awake minutes='30':
    scripts/android-awake.sh hold {{ minutes }}

# Restore the screen timeout the session's hold replaced.
sleep-again:
    scripts/android-awake.sh release

# The probe scripts call the same wait through scripts/android-awake.sh.
# Wait for the phone to be unlocked, buzzing it first so a human notices.
await-unlock timeout='120':
    scripts/android-awake.sh wait {{ timeout }}

# Save a screenshot to var/screens/NAME.png.
screenshot name='screen':
    mkdir -p {{ screens }}
    adb exec-out screencap -p > {{ screens }}/{{ name }}.png

# Each printed node shows its tap point, whether it is clickable, its label
# and its widget class.

# Dump the UI hierarchy and print every labelled node.
ui:
    python3 scripts/device-ui.py dump

# Print the nodes whose text or content description contains NEEDLE.
find needle:
    python3 scripts/device-ui.py find '{{ needle }}'

# Dump the UI, find the first node matching NEEDLE, and tap its centre.
tap-text needle:
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py tap-text '{{ needle }}'

# Hold the first node matching NEEDLE for DURATION ms.
long-press-text needle duration='800':
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py long-press-text '{{ needle }}' {{ duration }}

# Print its tap point once the node appears.

# Poll the hierarchy until a node matching NEEDLE appears, up to TIMEOUT seconds.
wait-text needle timeout='15':
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py wait-text '{{ needle }}' {{ timeout }}

# Tap the text field matching NEEDLE, then type CONTENT into it.
fill needle content:
    scripts/android-awake.sh wait
    python3 scripts/device-ui.py fill '{{ needle }}' '{{ content }}'

# The APK is built and checked first, so a stale codec cannot read the
# fixture; see scripts/android-device-fixtures.sh.

# Seed android/fixtures/devices.txt into the app's store.
fixtures:
    scripts/android-device-fixtures.sh
