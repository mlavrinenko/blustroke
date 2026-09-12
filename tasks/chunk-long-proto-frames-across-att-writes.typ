#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Chunk long proto frames across ATT writes",
  priority: 8,
  tags: ("cli", "ble"),
  status: done(2026, 9, 12),
)

== AS-IS

The CLI writes each encoded frame in a single ATT write. A ~780-byte snapshot
(several long sentences) failed on hardware with `BLE error: Operation is not
supported` and typed nothing, because the write exceeds the ATT long-write
limit. Frames under the limit work.


== TO-BE

The CLI splits the encoded frame into chunks the link accepts and writes them
in order on one connection, so snapshots up to `MAX_TEXT_LEN` type fully. The
dongle's `FrameReceiver` accumulator already reassembles partial frames, so
the firmware needs no change unless MTU handling demands one.


== Plan

+ Determine the usable ATT payload: use a known MTU if btleplug exposes one,
  otherwise write-with-response chunks up to 512 bytes (the long-write limit),
  and keep a conservative fallback.
+ Write the chunks in order, awaiting each, and fail fast if one is rejected
  (the accumulator clears on a decode error, so a gap cannot resync).
+ `--dry-run` keeps printing whole frames, unchanged.
+ Test: a synthetic frame just over the limit chunks correctly; desk test
  with the 780-byte sentence must type the whole text.


== Acceptance

+ The nine-repetition sentence snapshot types in full over one connection.
+ Short snapshots behave exactly as before.
+ `just check` is green.


== Non-goals

- Changing the `proto` wire format or the firmware accumulator.
- MTU negotiation policy or ATT flow control.


== Files

- src/ble.rs
- src/lib.rs
- tests/cli.rs
- CHANGELOG.md


== Risks

- Write-without-response would drop chunks silently; the CLI must use writes
  it can observe (with response) or accept the risk explicitly.
- BlueZ long-write behaviour can differ by adapter and kernel.
- A rejected middle chunk leaves the dongle's accumulator out of sync until
  the next decode error clears it; failing fast ends the session cleanly.


== Outcome

Verified on the dongle 2026-09-12: an ~810-character snapshot (the
quick-brown-fox sentence 18 times) typed in full over one connection, and
short snapshots behave as before. The CLI sends 20-byte ATT payloads because
`Peripheral::mtu()` can panic on BlueZ (`btleplug-0.13.0/src/bluez/peripheral.rs:145`).
Committed `f6b37df`; `just fix-check` green.

