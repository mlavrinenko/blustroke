#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Build the host CLI to stream text over BLE",
  priority: 8,
  tags: ("proto", "cli", "ble"),
  status: proposed(2026, 9, 11),
  links: depends-on("derive-minimal-corrections-from-text-snapshots.typ")
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 2],
)

== AS-IS

There is no way to send a frame to the dongle, so the protocol cannot be
exercised over the air and a desk demo is impossible.


== TO-BE

`blustroke type "text"` scans for the dongle's service, connects, and writes
encoded frames; `--dry-run` prints the frame bytes without touching the
radio. The transport sits behind a trait with a fake in tests, so the desk
test is the only part that needs the dongle.


== Plan

+ Add `btleplug` as a host-only dependency; keep it out of `proto`.
+ Implement scan/connect/write against the UUIDs from `proto`, plus a
  `Transport` trait and an in-memory fake.
+ Wire `blustroke type <text>` and `--dry-run` through `src/lib.rs`, keeping
  `src/main.rs` thin.
+ Integration-test the CLI with the fake; leave one ignored test for the
  real dongle until phase 1 lands.
+ `just fix-check`.


== Acceptance

+ `blustroke type hello --dry-run` prints the frame bytes a real write would
  send, covered by an `assert_cmd` test.
+ The BLE transport is behind a trait; no test needs an adapter.
+ `just fix-check` is green.


== Non-goals

- Pairing and security; v1 type works against an open dongle, pairing follows
  the phase 1 security work.
- Reconnect/retry loops; the CLI fails loudly.


== Files

- src/lib.rs
- src/ble.rs
- src/main.rs
- Cargo.toml
- tests/cli.rs


== Risks

- btleplug needs a working BlueZ adapter and permissions; --dry-run keeps the
  gate host-agnostic and the desk test becomes the only adapter-dependent
  step.
- The UUID constants must match the firmware's; both import them from
  `proto`, so a mismatch is a compile-time reference to the same constant.

