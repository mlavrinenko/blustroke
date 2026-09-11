#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Build nrfdfu from source and add a just flash recipe",
  priority: 8,
  tags: ("firmware", "tooling"),
  status: blocked(
    2026,
    9,
    11,
  )[Tool and recipes are in; the flash test is blocked on the udev fix committed as 341d13f in the nix config repo (the rule tagged the USB node, not the CDC-ACM tty, so nrfdfu gets EACCES). Needs \`sudo nixos-rebuild switch --flake\`, then a replug.],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 0 step],
)

== AS-IS

`nrfutil` is unusable here (unfree, SEGGER-licensed closure) and `nrfdfu`
is not installed. Flashing is a manual, undocumented step.


== TO-BE

The flake builds `nrfdfu` from source pinned to
`8a8e0adda6b0f44cf1ba9aee62c62a67df335137`, and `just flash <elf>` drives
the Open Bootloader over the already-wired udev rule.


== Plan

+ Add `nrfdfu` to the flake with `rustPlatform.buildRustPackage` at the
  pinned commit.
+ Add a `just flash` recipe that takes an ELF and reports cleanly when no
  DFU device is attached.
+ Flash a trivial image and confirm the dongle leaves DFU.


== Acceptance

+ `just flash <elf>` flashes the dongle in `1915:521f`.
+ With no device attached it fails with a clear message, not a panic.


== Non-goals

- SoftDevice or ZIP packaging; nrfdfu takes an ELF directly.


== Files

- flake.nix
- Justfile


== Risks

- The dongle needs reset-and-plug DFU entry until the app implements a
  software DFU jump; a crash-looping image may need one physical touch.

