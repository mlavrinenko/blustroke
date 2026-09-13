#!/usr/bin/env python3
"""Check pinned host keyboard layouts against the dongle's HID reports.

Run inside the layout VM (`just layout-vm`), as root. The script creates a
uhid keyboard carrying the exact boot-protocol report descriptor the firmware
advertises, replays one press+release per vector from a TSV, and reads what
libxkbcommon composes for each through `xkbcli interactive-evdev`. A vector
whose expected text does not come back exits non-zero.

The host's own keyboard layout is irrelevant: every vector names the XKB
layout the guest compiles its keymap from, and the only device fed is the
uhid keyboard. No dongle, no display server and no hardware are involved.
Dead-key compose is deliberately off, so each vector is one chord's direct
level output; `--enable-compose` is the extension point if a layout needs it.
"""

from __future__ import annotations

import argparse
import os
import re
import signal
import struct
import subprocess
import sys
import time
from dataclasses import dataclass

UHID_DEVICE = "/dev/uhid"
UHID_CREATE2 = 11
UHID_INPUT2 = 12
BUS_USB = 0x03
DONGLE_VENDOR = 0x4C4B
DONGLE_PRODUCT = 0x4253
DEVICE_NAME = "blustroke layout check"

# usbd-hid 0.10.2's KeyboardReport descriptor, the one firmware/src/main.rs
# advertises: eight-byte boot reports, a modifier byte plus up to six usages.
REPORT_DESCRIPTOR = bytes.fromhex(
    "05010906a101050719e029e715002501750195088102"
    "190029ff26ff00750895018103"
    "050819012905250175019505910295039103"
    "0507190029dd26ff00750895068100c0"
)

# Fields of one `key down` line of `xkbcli interactive-evdev --uniline`. The
# unicode field is padded empty (`[   ]`) both for keys that produce no
# character and for U+0020, so a literal space is recovered from the keysym.
UNICODE_FIELD = re.compile(r" unicode \[ (.*?) \]")
SPACE_KEYSYM = re.compile(r" keysyms \[ space ")


@dataclass(frozen=True)
class Vector:
    """One chord and the text the guest's keymap must compose for it."""

    layout: str
    variant: str
    mods: int
    usage: int
    expected: str


class CheckError(Exception):
    """The check could not run to a verdict, as opposed to failing one."""


def parse_vectors(path: str) -> list[Vector]:
    vectors: list[Vector] = []
    with open(path, encoding="utf-8") as handle:
        for number, line in enumerate(handle, start=1):
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#"):
                continue
            fields = line.split("\t")
            if len(fields) != 5:
                raise CheckError(f"{path}:{number}: want 5 tab-separated fields, saw {len(fields)}")
            layout, variant, mods, usage, expected = fields
            try:
                mods, usage = int(mods, 16), int(usage, 16)
            except ValueError as error:
                raise CheckError(f"{path}:{number}: mods and usage are hex: {error}") from error
            if not layout or not expected:
                raise CheckError(f"{path}:{number}: layout and expected must not be empty")
            vectors.append(Vector(layout, variant, mods, usage, expected))
    if not vectors:
        raise CheckError(f"{path}: no vectors")
    return vectors


def write_event(fd: int, event_type: int, payload: bytes) -> None:
    # The kernel zero-extends a short uhid_event, so type plus the used fields
    # is a complete write; no four-kilobyte padding is needed.
    os.write(fd, struct.pack("<I", event_type) + payload)


def create_uhid() -> int:
    fd = os.open(UHID_DEVICE, os.O_RDWR)
    payload = (
        DEVICE_NAME.encode().ljust(128, b"\0")
        + bytes(64)  # phys
        + bytes(64)  # uniq
        + struct.pack("<HHIIII", len(REPORT_DESCRIPTOR), BUS_USB, DONGLE_VENDOR, DONGLE_PRODUCT, 1, 0)
        + REPORT_DESCRIPTOR
    )
    write_event(fd, UHID_CREATE2, payload)
    return fd


def wait_for_device(name: str, timeout: float = 15.0) -> str:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            events = os.listdir("/dev/input")
        except FileNotFoundError:
            events = []
        for event in events:
            if not event.startswith("event"):
                continue
            try:
                with open(f"/sys/class/input/{event}/device/name", encoding="utf-8") as handle:
                    if handle.read().strip() == name:
                        return event
            except OSError:
                continue
        time.sleep(0.05)
    raise CheckError(f"uhid keyboard {name!r} never appeared in /dev/input")


def wait_until_opened(proc: subprocess.Popen, event: str, timeout: float = 10.0) -> None:
    # xkbcli scans /dev/input at startup and does not hotplug: reports sent
    # before it opens the event node are lost, so wait for the open itself.
    target = f"/dev/input/{event}"
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            output, _ = proc.communicate()
            raise CheckError(f"xkbcli exited before opening {target}: {output.decode(errors='replace').strip()}")
        try:
            descriptors = os.listdir(f"/proc/{proc.pid}/fd")
        except FileNotFoundError:
            descriptors = []
        for descriptor in descriptors:
            try:
                if os.readlink(f"/proc/{proc.pid}/fd/{descriptor}") == target:
                    return
            except OSError:
                continue
        time.sleep(0.02)
    raise CheckError(f"xkbcli never opened {target}")


def replay(fd: int, vector: Vector) -> None:
    report = bytes([vector.mods, 0, vector.usage, 0, 0, 0, 0, 0])
    write_event(fd, UHID_INPUT2, struct.pack("<H", len(report)) + report)
    time.sleep(0.03)
    write_event(fd, UHID_INPUT2, struct.pack("<H", 8) + bytes(8))
    time.sleep(0.05)


def compose(fd: int, event: str, vectors: list[Vector]) -> str:
    layout, variant = vectors[0].layout, vectors[0].variant
    command = ["xkbcli", "interactive-evdev", "--uniline", "--layout", layout]
    if variant != "-":
        command += ["--variant", variant]
    proc = subprocess.Popen(
        command,
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    try:
        wait_until_opened(proc, event)
        for vector in vectors:
            replay(fd, vector)
        time.sleep(0.2)
    finally:
        proc.send_signal(signal.SIGTERM)
    try:
        output, _ = proc.communicate(timeout=5)
    except subprocess.TimeoutExpired:
        proc.kill()
        output, _ = proc.communicate()
    return output.decode(errors="replace")


def grouped(vectors: list[Vector]) -> dict[tuple[str, str], list[Vector]]:
    groups: dict[tuple[str, str], list[Vector]] = {}
    for vector in vectors:
        groups.setdefault((vector.layout, vector.variant), []).append(vector)
    return groups


def composed_chars(log: str) -> list[str]:
    """The characters `xkbcli --uniline` reported, one per key-down with text."""
    chars: list[str] = []
    for line in log.splitlines():
        match = UNICODE_FIELD.search(line)
        if not match:
            continue
        text = match.group(1)
        if not text.strip():
            text = " " if SPACE_KEYSYM.search(line) else ""
        if text:
            chars.append(text)
    return chars


def main() -> int:
    parser = argparse.ArgumentParser(description="check host layouts in the pinned VM")
    parser.add_argument("vectors", help="TSV of layout/variant/mods/usage/expected rows")
    args = parser.parse_args()

    try:
        vectors = parse_vectors(args.vectors)
        fd = create_uhid()
        try:
            event = wait_for_device(DEVICE_NAME)
            rows: list[tuple[bool, Vector, str | None]] = []
            for group in grouped(vectors).values():
                log = compose(fd, event, group)
                composed = composed_chars(log)
                for index, vector in enumerate(group):
                    actual = composed[index] if index < len(composed) else None
                    rows.append((actual == vector.expected, vector, actual))
                if len(composed) != len(group):
                    print(f"note: {group[0].layout}: {len(composed)} chars for {len(group)} chords\n{log}")
        finally:
            os.close(fd)
    except (CheckError, OSError) as error:
        print(f"layout-vm: {error}", file=sys.stderr)
        return 1

    for ok, vector, actual in rows:
        verdict = "ok  " if ok else "FAIL"
        detail = "ok" if ok else f"expected {vector.expected!r}, composed {actual!r}"
        print(f"{verdict} {vector.layout:2} {vector.variant:4} {vector.mods:02x}+{vector.usage:02x}  {detail}")
    failed = [row for row in rows if not row[0]]
    if failed:
        print(f"\nlayout-vm: {len(failed)} of {len(rows)} vectors failed", file=sys.stderr)
        return 1
    layouts = sorted({vector.layout for vector in vectors})
    print(f"\nlayout-vm: {len(rows)} vectors over {len(layouts)} layouts ({', '.join(layouts)}) composed correctly")
    return 0


if __name__ == "__main__":
    sys.exit(main())
