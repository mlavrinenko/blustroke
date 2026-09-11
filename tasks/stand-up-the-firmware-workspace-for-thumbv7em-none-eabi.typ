#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Stand up the firmware workspace for thumbv7em-none-eabi",
  priority: 9,
  tags: ("firmware", "tooling"),
  status: done(
    2026,
    9,
    11,
  )[Built: ARM ELF at 0x1000..0x1480, rust-overlay toolchain, fix-check green.],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 0 step],
)

== AS-IS

The repo is a std host CLI only. No firmware crate exists, and the
nixpkgs rustc ships no cross `core`, so nothing builds for the dongle.


== TO-BE

`firmware/` is a separate `no_std` crate that builds for
`thumbv7em-none-eabi` with a `memory.x` matching the PCA10059 Open
Bootloader (app at `0x1000`, MBR and bootloader reserved).


== Plan

+ Supply the cross target to the dev shell (rustup-style provider).
+ Create `firmware/` with `.cargo/config.toml`, `memory.x` and an empty
  `main` that links.
+ Build it and fix the linker/`memory.x` details.


== Acceptance

+ `nix develop -c cargo build --manifest-path firmware/Cargo.toml
  --target thumbv7em-none-eabi` succeeds and produces an ELF. (`firmware/`
  is its own workspace, so the root `-p firmware` form cannot work.)
+ `memory.x` reserves the bootloader and settings regions.


== Non-goals

- Any radio or USB code; this ends at an empty main.


== Files

- flake.nix
- firmware/Cargo.toml
- firmware/.cargo/config.toml
- firmware/memory.x
- firmware/src/main.rs


== Risks

- The `memory.x` must match the Nordic Open Bootloader (`0x1000` app
  region, `0xE0000` bootloader), not the Adafruit layout RMK carries.

