# The nRF52840 dongle workspace, built outside the root workspace. The `cd`
# matters in every recipe: cargo reads `.cargo/config.toml` from the working
# directory, so `--manifest-path` from the repo root drops the target and the
# `-Tlink.x` link argument.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

[doc("Build the dongle firmware (debug).")]
build *ARGS:
    cd firmware && cargo build {{ ARGS }}

# The unoptimized debug image nearly fills the app region, so the shipped image
# is the release one.
[doc("Build the image `just fw flash` writes.")]
release *ARGS:
    cd firmware && cargo build --release {{ ARGS }}

# The dongle must already be in DFU mode (USB 1915:521f): press RESET and replug
# while the button is held. Builds the release image first; pass ELF=... to
# flash a different one.
[doc("Flash an ELF onto the nRF52840 Dongle over the Open Bootloader.")]
flash elf='firmware/target/thumbv7em-none-eabi/release/firmware': release
    nrfdfu {{ elf }}

[doc("Check the firmware workspace formatting.")]
fmt:
    cd firmware && cargo fmt --all -- --check

# No `--all-targets`: the `test` target would need the host `test` crate, which
# does not exist for `thumbv7em-none-eabi`.
[doc("Lint the firmware for a bare-metal target.")]
clippy:
    cd firmware && cargo clippy -q -- -D warnings

[doc("Find unused dependencies in the firmware workspace.")]
machete:
    cd firmware && cargo machete
