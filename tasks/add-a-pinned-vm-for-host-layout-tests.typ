#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a pinned VM for host layout tests",
  priority: 6,
  tags: ("android", "testing"),
  status: proposed(2026, 9, 13),
)

== AS-IS

Layout work is verified against whatever the developer's session has
configured, so exercising a second layout means mutating the host's input
configuration, and two layouts cannot be compared side by side. `xkbcli
how-to-type` pins the mapping data, but the end-to-end check (a chord arrives,
a layout composes it) needs a focused text field on a machine whose layout is
known. The maintainer's own PC does not carry the extra layouts and is not to
be reconfigured, so the check must own its machine. This is the verification
step the generator and the layout-switch work both depend on, so it lands
before either grows past US and Russian.


== TO-BE

A pinned, headless NixOS VM that boots with the layouts under test (de, fr,
es, ru, us) and nothing else. A recipe starts it, passes the dongle's USB HID
device through, and runs a script that switches layouts deterministically and
reads back what the guest received, so a mapping bug is a failing exit code
rather than a human squinting at a text field.


== Plan

+ Add the VM as a flake output (a `nixosTest` or a microvm) with the layouts
  in its XKB configuration and no display server.
+ Pass the dongle through (QEMU USB passthrough or USB/IP) and confirm the
  guest's kernel sees the HID keyboard.
+ Script the check: from the host, type with the CLI; inside, read the
  keysym or text and assert it per layout.
+ Document the recipe, its hardware needs and how to add a layout.


== Acceptance

+ One recipe boots the VM and runs the check headless, exiting non-zero on a
  wrong mapping.
+ The check covers at least two layouts, one of which needs AltGr.
+ The recipe prints the hardware it needs and works with the host in any of
  its own layouts.


== Non-goals

- A graphical desktop in the guest.
- Testing the phone app or the model path.
- Replacing the in-process layout unit tests.


== Files

- Justfile
- flake.nix
- docs/development.md


== Risks

- Passing a BLE dongle into QEMU can be flaky; the fallback is an emulated
  HID device fed the same frames, which tests less.
- VM boot cost makes this a maintainer check, never a `just check` arm.

