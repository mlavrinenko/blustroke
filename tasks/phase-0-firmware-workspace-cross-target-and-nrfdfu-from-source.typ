#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "phase 0: firmware workspace, cross target and nrfdfu from source",
  priority: 9,
  tags: ("firmware", "tooling"),
  estimate: (turns: 1),
  status: proposed(2026, 9, 11),
)

== AS-IS

The repo is a std host CLI only. `nixpkgs` has no `thumbv7em-none-eabi`
target for its rustc, no firmware workspace exists, and `nrfdfu` (the only
DFU path that avoids the unfree, SEGGER-licensed `nrfutil`) is not
installed.


== TO-BE

`firmware/` is a separate `no_std` workspace that builds for
`thumbv7em-none-eabi`, the flake supplies the target and a `nrfdfu` runner
pinned to `8a8e0adda6b0f44cf1ba9aee62c62a67df335137`, and every firmware
gate runs through `just` and mmz like the rest of the repo.


== Plan

+ Add the cross target to the dev shell (rustup-style provider; nixpkgs
  rustc ships no cross `core`).
+ Build `nrfdfu` from source in the flake, pinned to the commit above, and
  wire a `just flash` runner that takes the ELF.
+ Create `firmware/` with a `thumbv7em-none-eabi` `no_std` crate and a
  `memory.x` matching the PCA10059 Open Bootloader (`FLASH 0x1000`,
  `bootloader`/MBR reserved at the top).
+ Extend `.mmz/config.yaml`, `outdatty.yaml` and `deny.toml` for the new
  crate (allow `LicenseRef-Nordic-5-Clause`, `BSD-3-Clause`).
+ `just fix-check` green with the firmware workspace in tree.


== Acceptance

+ `nix develop -c cargo build -p firmware --target thumbv7em-none-eabi`
  succeeds.
+ `just flash` drives `nrfdfu` and errors cleanly with no device attached.
+ `just check` and `just fix-check` are green.


== Non-goals

- Any radio or USB code; this task ends at a blinking-free empty main and a
  proven toolchain.


== Files

- flake.nix
- Justfile
- .mmz/config.yaml
- outdatty.yaml
- deny.toml
- firmware/Cargo.toml
- firmware/memory.x


== Risks

- The embassy/nrf-pac git pins may fight `nrf-sdc 0.4.0`; resolve at build
  time or fall back to backporting the two USBD commits onto 0.11.0.

