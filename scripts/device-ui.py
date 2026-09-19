#!/usr/bin/env python3
"""Read and act on the attached phone's UI hierarchy.

`just device ui` prints every labelled node on screen, `find NEEDLE` filters
that list, and the action verbs drive the first ranked match: `tap-text` taps
it, `long-press-text` holds it, `wait-text` polls until it appears, and `fill`
taps an editable match and types into it. Coordinates print as the tap point,
so `just device click X Y` can take them straight from `ui`.

A Compose node can carry its label with no bounds of its own (the bottom-bar
destinations do); the tap point then comes from the nearest ancestor with a
real rectangle, which is the container the finger would hit anyway.

The raw dump stays at var/screens/ui.xml for a closer look. The script needs
only the standard library and the `adb` on the dev shell's PATH.
"""

import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

REMOTE = "/sdcard/ui.xml"
LOCAL = Path("var/screens/ui.xml")
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
LONG_PRESS_MS = 800
WAIT_POLL_S = 0.5
WAIT_TIMEOUT_S = 15
USAGE = (
    "usage: device-ui.py dump | find NEEDLE... | tap-text NEEDLE"
    " | long-press-text NEEDLE [MS] | wait-text NEEDLE [SECONDS] | fill NEEDLE TEXT"
)


def adb(*args):
    """Run adb, stream its stderr, and return stdout."""
    return subprocess.run(
        ["adb", *args],
        check=True,
        text=True,
        stdout=subprocess.PIPE,
    ).stdout


def dump():
    """Dump the hierarchy on the device, mirror it, and return the XML."""
    adb("shell", "uiautomator", "dump", REMOTE)
    xml = adb("shell", "cat", REMOTE)
    LOCAL.parent.mkdir(parents=True, exist_ok=True)
    LOCAL.write_text(xml, encoding="utf-8")
    return xml


def center(bounds):
    """The middle of a non-empty `[x1,y1][x2,y2]` rect, or None."""
    match = BOUNDS.match(bounds)
    if not match:
        return None
    x1, y1, x2, y2 = map(int, match.groups())
    if x2 <= x1 or y2 <= y1:
        return None
    return (x1 + x2) // 2, (y1 + y2) // 2


def tap_target(node, parents):
    """The node to tap for `node`: itself, or its nearest anchored ancestor."""
    current = node
    while current is not None:
        point = center(current.get("bounds", ""))
        if point:
            return current, point
        current = parents.get(current)
    return None, None


def labelled_nodes(xml):
    """Every labelled node with the point a tap for it would land on."""
    root = ET.fromstring(xml)
    parents = {child: parent for parent in root.iter("node") for child in parent}
    for node in root.iter("node"):
        text = node.get("text", "")
        desc = node.get("content-desc", "")
        if not (text or desc):
            continue
        target, point = tap_target(node, parents)
        clickable = node.get("clickable") == "true" or (
            target is not None and target.get("clickable") == "true"
        )
        yield {
            "label": text or desc,
            "text": text,
            "desc": desc,
            "point": point,
            "kind": node.get("class", "").rsplit(".", 1)[-1],
            "clickable": clickable,
        }


def show(nodes):
    for node in nodes:
        point = node["point"]
        at = f"{point[0]},{point[1]}" if point else "?"
        kind = "tap" if node["clickable"] else "   "
        print(f"{at:>10}  {kind}  {node['label']!r}  [{node['kind']}]")


def matches(nodes, needle):
    """Nodes containing NEEDLE, exact and clickable matches first.

    A needle can name both a heading and an icon beside it ("Speech models"
    matches the uppercase title too); ranking the exact, clickable match first
    makes the action verbs hit the control the finger should.
    """
    lowered = needle.lower()

    def rank(node):
        if node["text"] == needle or node["desc"] == needle:
            tier = 0
        elif node["text"].lower() == lowered or node["desc"].lower() == lowered:
            tier = 1
        else:
            tier = 2
        return tier, 0 if node["clickable"] else 1

    hits = [node for node in nodes if lowered in node["text"].lower() or lowered in node["desc"].lower()]
    return sorted(hits, key=rank)


def point_of(node, needle):
    if node["point"] is None:
        sys.exit(f"{needle!r} has no anchored bounds; use `just device click X Y`")
    return node["point"]


def resolve(nodes, needle):
    hits = matches(nodes, needle)
    if not hits:
        sys.exit(f"no node matching {needle!r}; run `just device ui`")
    show([hits[0]])
    return hits[0]


def tap(point):
    adb("shell", "input", "tap", str(point[0]), str(point[1]))


def press(point, duration):
    adb(
        "shell", "input", "swipe",
        str(point[0]), str(point[1]), str(point[0]), str(point[1]), str(duration),
    )
    print(f"pressed {point[0]} {point[1]} for {duration} ms")


def wait_for(needle, timeout):
    deadline = time.monotonic() + timeout
    while True:
        hits = matches(labelled_nodes(dump()), needle)
        if hits:
            return hits[0]
        if time.monotonic() >= deadline:
            sys.exit(f"no node matching {needle!r} within {timeout:g}s; run `just device ui`")
        time.sleep(WAIT_POLL_S)


def main():
    args = sys.argv[1:]
    if not args:
        sys.exit(USAGE)
    command, rest = args[0], args[1:]

    if command == "dump":
        show(labelled_nodes(dump()))
    elif command == "find":
        if not rest:
            sys.exit(USAGE)
        nodes = labelled_nodes(dump())
        for needle in rest:
            hits = matches(nodes, needle)
            if not hits:
                sys.exit(f"no node matching {needle!r}; run `just device ui`")
            show(hits)
    elif command in ("tap-text", "long-press-text", "wait-text"):
        if not rest:
            sys.exit(USAGE)
        needle = rest[0]
        if command == "wait-text":
            node = wait_for(needle, float(rest[1]) if len(rest) > 1 else WAIT_TIMEOUT_S)
            show([node])
        else:
            node = resolve(labelled_nodes(dump()), needle)
            point = point_of(node, needle)
            if command == "tap-text":
                tap(point)
                print(f"tapped {needle!r} at {point[0]} {point[1]}")
            else:
                press(point, int(rest[1]) if len(rest) > 1 else LONG_PRESS_MS)
    elif command == "fill":
        if len(rest) < 2:
            sys.exit(USAGE)
        needle, content = rest[0], rest[1]
        nodes = labelled_nodes(dump())
        fields = [node for node in matches(nodes, needle) if "EditText" in node["kind"]]
        if not fields:
            sys.exit(f"no editable node matching {needle!r}; run `just device ui`")
        node = fields[0]
        show([node])
        point = point_of(node, needle)
        tap(point)
        adb("shell", "input", "text", content)
        print(f"typed into {needle!r} at {point[0]} {point[1]}")
    else:
        sys.exit(USAGE)


if __name__ == "__main__":
    main()
