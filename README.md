# blustroke

[![CI](https://github.com/mlavrinenko/blustroke/actions/workflows/ci.yml/badge.svg)](https://github.com/mlavrinenko/blustroke/actions/workflows/ci.yml)
[![crates.io](https://img.shields.io/crates/v/blustroke.svg)](https://crates.io/crates/blustroke)
[![License: MIT](https://img.shields.io/crates/l/blustroke.svg)](LICENSE-MIT)

Bluetooth dongle keystroke passthrough

## Install

### From crates.io

```bash
cargo install blustroke
```

### From binary releases

Download a pre-built binary from the
[latest release](https://github.com/mlavrinenko/blustroke/releases/latest).

## Usage

```bash
blustroke type "hello" --dry-run   # print the encoded frames; no radio
blustroke type "hello"             # find the dongle and type it
blustroke type "hello wrold" "hello world" "hel"   # corrections in one session
```

The dongle must be powered and advertising. The CLI scans for its service,
connects, and writes a reset frame followed by each text snapshot in order, so
the host ends up with the last snapshot, corrected from the previous one.

## Development

Prerequisites: [Nix](https://nixos.org/) with flakes enabled.

```bash
direnv allow         # or: nix develop
just install-hooks   # pre-commit hook running the (memoized) gate

just check           # fmt, clippy, tests, unused deps, file size, drift, copy-paste
just deny            # cargo-deny: advisories, licenses, bans (needs network)
just build
just test
just cover           # code coverage via cargo-llvm-cov (70% minimum)
just fmt             # format code
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for coding conventions.

## License

MIT
