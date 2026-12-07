#!/usr/bin/env bash
# Source-only helper for the Android probes: read, patch and write back the
# app's SharedPreferences XML through `run-as`.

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
