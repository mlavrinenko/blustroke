#!/usr/bin/env bash
#
# Source-only helper for the Android probes: read, patch and write back the
# app's SharedPreferences XML through `run-as`, so a probe can seed the
# preferences it needs and put the user's copy back on exit. The XML is
# Android's plain map document; a value's type follows its shape (true/false
# is a boolean, digits an int, anything else a string).
#
# The patch edits the document line by line rather than parsing it: the app
# writes its device book with `&#31;` and `&#30;` separators, character
# references to control characters that no XML 1.0 parser accepts. Parsing
# would drop the whole document and reset every pref the probe did not name.
#
# Usage: . scripts/android-prefs.sh
#   prefs_pull PKG FILE         copy the live prefs to FILE; true when non-empty
#   prefs_seed PKG FILE NAME[:KIND]=VALUE...
#                               patch FILE and write it back to the app; KIND
#                               is boolean, int or string and defaults to the
#                               value's shape (true/false, digits, else string)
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

try:
    lines = open(sys.argv[1], encoding="utf-8").read().splitlines()
except OSError:
    lines = []
if not any(line.strip() == "</map>" or "</map>" in line for line in lines):
    lines = ["<?xml version='1.0' encoding='utf-8' standalone='yes' ?>", "<map>", "</map>"]


def element(name, kind, value):
    if kind == "boolean":
        return f'<boolean name="{name}" value="{value}" />'
    if kind == "int":
        return f'<int name="{name}" value="{value}" />'
    escaped = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return f'<string name="{name}">{escaped}</string>'


for pair in sys.argv[2:]:
    name, value = pair.split("=", 1)
    if ":" in name:
        name, kind = name.rsplit(":", 1)
    elif value in ("true", "false"):
        kind = "boolean"
    elif value.lstrip("-").isdigit():
        kind = "int"
    else:
        kind = "string"
    replacement = element(name, kind, value)
    for index, line in enumerate(lines):
        if line.lstrip().startswith("<") and f'name="{name}"' in line:
            lines[index] = replacement
            break
    else:
        for index, line in enumerate(lines):
            if line.strip() == "</map>":
                lines.insert(index, replacement)
                break
        else:
            lines[-1] = lines[-1].replace("</map>", replacement + "</map>")
print("\n".join(lines))
PY
    [ -s "$file.new" ] || {
        echo "prefs_seed: refusing to write empty prefs" >&2
        rm -f "$file.new"
        return 1
    }
    adb shell run-as "$pkg" tee shared_prefs/blustroke.xml <"$file.new" >/dev/null
    rm -f "$file.new"
}
