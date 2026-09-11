# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- `proto` crate: the frame codec, the GATT UUIDs, and golden vectors.
- `blustroke type <text>`: a BLE-host CLI that sends text snapshots to the
  dongle; `--dry-run` prints the encoded frame without using the radio.
- `0x04 Reset`: a payload-less frame that clears the dongle's typing shadow,
  so a repeated snapshot types again; `blustroke type` sends it before each
  text snapshot.
