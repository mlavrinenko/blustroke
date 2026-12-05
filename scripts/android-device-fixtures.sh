#!/usr/bin/env bash
#
# `just device fixtures` — seed the tracked device fixture
# (android/fixtures/devices.txt) onto an attached debug device, so a device
# check starts from a known book — Russian typing, two layouts, several
# languages — instead of manual tapping. The fixture is validated through
# DeviceBookTest first, so a malformed file aborts before the device is
# touched. Needs a debuggable `com.blustroke.app` (`run-as`); it writes the
# two profile keys into shared_prefs/blustroke.xml, leaves the app's other
# settings alone, then reads the file back and fails loudly when the bytes did
# not land. It stops when the installed build is older than the APK it just
# built, so a stale codec cannot drop the fixture.
set -euo pipefail
. "$(dirname "${BASH_SOURCE[0]}")/android-device.sh"

pkg=com.blustroke.app
fixture=android/fixtures/devices.txt
apk=android/app/build/outputs/apk/debug/app-debug.apk

if ! adb get-state >/dev/null 2>&1; then
    echo 'android-device-fixtures: no device or emulator attached (adb get-state failed)' >&2
    exit 1
fi

# One Gradle call validates the fixture and builds the APK: the fixture is
# pinned to the current codec, so the device must be running that build.
(cd android && ./gradlew -q :app:assembleDebug :app:testDebugUnitTest --tests 'com.blustroke.app.DeviceBookTest')

installed=$(adb shell pm path "$pkg" 2>/dev/null | sed 's/^package://' | tr -d '\r')
if [ -z "$installed" ]; then
    echo "android-device-fixtures: $pkg is not installed; run \`just android install\`" >&2
    exit 1
fi
if ! adb shell run-as "$pkg" true >/dev/null 2>&1; then
    echo "android-device-fixtures: $pkg is not debuggable (run-as failed)" >&2
    exit 1
fi

# A stale install silently drops records the current codec wrote — an older
# build may not know the field count — so compare the installed APK to the
# one just built and stop rather than seed a store the app cannot read.
installed_mtime=$(adb shell stat -c %Y "$installed" | tr -d '\r')
if [ "$installed_mtime" -lt "$(stat -c %Y "$apk")" ]; then
    echo "android-device-fixtures: the installed $pkg predates $apk; run \`just android install\` so the device codec matches the fixture" >&2
    exit 1
fi

existing=$(mktemp)
xml=$(mktemp)
back=$(mktemp)
trap 'rm -f "$existing" "$xml" "$back"' EXIT

# Stop the app BEFORE touching the store: a live process holds it in memory
# and would flush it back over the file.
adb shell am force-stop "$pkg"
adb exec-out run-as "$pkg" cat shared_prefs/blustroke.xml > "$existing" 2>/dev/null || true

# Encode the fixture as the SharedPreferences XML Android reads, reusing the
# existing file so the app's other settings survive. Android's writer
# escapes `&`, `<`, `>` and every C0 control byte as a decimal reference
# (U+001F becomes `&#31;`), so the store the codec tolerates round-trips
# through the platform's own format.
python3 - "$fixture" "$existing" > "$xml" <<'PY'
import re
import sys

values = {}
with open(sys.argv[1], encoding="utf-8") as handle:
    for raw in handle:
        line = raw.rstrip("\n")
        if not line or line.startswith("#"):
            continue
        key, _, value = line.partition("=")
        values[key] = value
missing = {"active_device", "devices"} - values.keys()
if missing:
    raise SystemExit("fixture is missing: " + ", ".join(sorted(missing)))

def escape(value):
    out = []
    for ch in value:
        if ch == "&":
            out.append("&amp;")
        elif ch == "<":
            out.append("&lt;")
        elif ch == ">":
            out.append("&gt;")
        elif ch == '"':
            out.append("&quot;")
        elif ord(ch) < 0x20:
            out.append("&#%d;" % ord(ch))
        else:
            out.append(ch)
    return "".join(out)

def element(key):
    return '<string name="%s">%s</string>' % (key, escape(values[key]))

try:
    with open(sys.argv[2], encoding="utf-8") as handle:
        xml = handle.read()
except FileNotFoundError:
    xml = ""

if xml.strip():
    for key in ("active_device", "devices"):
        pattern = re.compile(r'<string name="%s">.*?</string>' % re.escape(key), re.S)
        if pattern.search(xml):
            xml = pattern.sub(lambda _match, e=element(key): e, xml)
        else:
            xml = xml.replace("</map>", "    " + element(key) + "\n</map>", 1)
    for key in ("active_device", "devices"):
        if element(key) not in xml:
            raise SystemExit("could not place " + key + " in the existing store")
else:
    xml = (
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
        + "<map>\n"
        + "".join("    " + element(key) + "\n" for key in ("active_device", "devices"))
        + "</map>\n"
    )
sys.stdout.write(xml)
PY

adb shell run-as "$pkg" mkdir -p shared_prefs
adb shell "run-as $pkg sh -c 'cat > shared_prefs/blustroke.xml'" < "$xml"

# Read the store back rather than trust the write: the XML is Android's
# format, not ours, and `run-as` truncates silently if it cannot write. The
# file compared against still carries every setting the merge preserved.
adb exec-out run-as "$pkg" cat shared_prefs/blustroke.xml > "$back"
if ! cmp -s "$xml" "$back"; then
    echo 'android-device-fixtures: seeded file did not read back unchanged' >&2
    diff -u "$xml" "$back" >&2 || true
    exit 1
fi
adb shell am force-stop "$pkg"

active=$(sed -n 's/^active_device=//p' "$fixture")
echo "seeded $fixture onto $pkg (active $active)"
