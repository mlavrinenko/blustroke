# The nRF52840 dongle workspace, built outside the root workspace. The `cd`
# matters in every recipe: cargo reads `.cargo/config.toml` from the working
# directory, so `cargo build --manifest-path firmware/...` from the repo root
# silently drops the target and the `-Tlink.x` link argument, producing a
# mis-linked ELF.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Build the dongle firmware (debug).
build *ARGS:
    cd firmware && cargo build {{ ARGS }}

# The unoptimized debug image nearly fills the app region, so the shipped
# image is the release one.

# Build the image `just fw flash` writes.
release *ARGS:
    cd firmware && cargo build --release {{ ARGS }}

# The dongle must already be in DFU mode (USB 1915:521f): press RESET and
# replug while the button is held. Reading the CDC-ACM port needs the udev
# uaccess rule from ~/.nix; nrfdfu exits with a plain "no matching USB serial
# device found" message when no DFU device is attached, so no guard is needed
# here. Builds the release image first; pass ELF=... to flash a different one.

# Flash an ELF onto the nRF52840 Dongle over the Open Bootloader.
flash elf='firmware/target/thumbv7em-none-eabi/release/firmware': release
    nrfdfu {{ elf }}

# Firmware-workspace gates. There is no firmware test arm: the crate is
# `no_std` for a bare-metal target and has no host-runnable tests yet.

# Check the firmware workspace formatting.
fmt:
    cd firmware && cargo fmt --all -- --check

# Lint the firmware for a bare-metal target.
clippy:
    # No `--all-targets`: the `test` target would need the host `test` crate,
    # which does not exist for `thumbv7em-none-eabi`, so it cannot compile.
    cd firmware && cargo clippy -q -- -D warnings

# Find unused dependencies in the firmware workspace.
machete:
    cd firmware && cargo machete
