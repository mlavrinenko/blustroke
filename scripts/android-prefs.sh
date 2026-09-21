#!/usr/bin/env bash
#
# Source-only helper for the Android probes: read, patch and write back the
# app's SharedPreferences XML through `run-as`, so a probe can seed the
# preferences it needs and put the user's copy back on exit. The XML is
# Android's plain map document; a value's type follows its shape (true/false
# is a boolean, digits an int, anything else a string).
#
# Usage: . scripts/android-prefs.sh
#   prefs_pull PKG FILE         copy the live prefs to FILE; true when non-empty
#   prefs_seed PKG FILE NAME=VALUE...
#                               patch FILE and write it back to the app
#
# The caller owns FILE and its lifecycle; `prefs_seed` leaves FILE as the
# caller's copy so it can be pushed back by a trap.

prefs_pull() { # $1 package, $2 local file
    adb exec-out run-as "$1" cat shared_prefs/blustroke.xml >"$2" 2>/dev/null || true
    [ -s "$2" ]
}

prefs_seed() { # $1 package, $2 local file, $3.. name=value
    local pkg=$1 file=$2
    shift 2
    python3 - "$file" "$@" <<'PY' >"$file.new"
import sys
import xml.etree.ElementTree as ET

try:
    root = ET.parse(sys.argv[1]).getroot()
except (ET.ParseError, OSError):
    root = ET.Element("map")
for pair in sys.argv[2:]:
    name, value = pair.split("=", 1)
    if value in ("true", "false"):
        kind = "boolean"
    elif value.lstrip("-").isdigit():
        kind = "int"
    else:
        kind = "string"
    for node in root.findall(kind):
        if node.get("name") == name:
            if kind == "string":
                node.text = value
            else:
                node.set("value", value)
            break
    else:
        child = ET.SubElement(root, kind, {"name": name})
        if kind == "string":
            child.text = value
        else:
            child.set("value", value)
print("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>")
print(ET.tostring(root, encoding="unicode"))
PY
    adb shell run-as "$pkg" tee shared_prefs/blustroke.xml <"$file.new" >/dev/null
    rm -f "$file.new"
}
