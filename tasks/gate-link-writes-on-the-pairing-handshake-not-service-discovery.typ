#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Gate link writes on the pairing handshake, not service discovery",
  priority: 5,
  tags: ("android", "ble"),
  status: done(2026, 9, 19),
)

== Repro

With a paired dongle, start Listening on the Honor and read
`adb logcat -s BlustrokeService BlustrokeLink`: `connected; discovering
services` and `dongle protocol version 4` are followed within a second by
`session start failed: writeCharacteristic did not start`, then by `The
dongle did not accept data after pairing.` The Pairing page shows the same
error, and it returns on every Listen.


== AS-IS

`DongleLink.isLinked()` is `gatt != null && rx != null`: true once the RX
characteristic is discovered, which happens inside `connectTo` before
`establish` waits for the pairing state and calls `finishLinked` (the
authenticated Ping). `DictationService.ensureSession` trusts that method, so
since the dongle hunt moved to its own thread the sender can write a frame
while the handshake is still in flight; the write is refused
(`writeCharacteristic did not start`), retried on every drain, and the
handshake's own Ping then fails and publishes `pairing_error_write`. Before
the parallel link the worker was blocked inside `connectLink`, which hid the
race on the speech path but never fixed it for the clear, undo, chord and
command paths.


== TO-BE

`isLinked()` means discovered, handshaken and writable. A `ready` flag is
set only where the link publishes `Linked` (the old-firmware bond proof and
`finishLinked`), and cleared on every new connection, `closeGatt`, `close`
and `fail`. The sender's `ensureSession` refuses a not-ready link, so no
frame can race the handshake; the Linked state still calls
`scheduleSend`, which catches the current segment up the moment the link
is truly up.


== Plan

+ Add the `ready` flag to `DongleLink`, fold it into `isLinked()`, and set
  and clear it at the two Linked publishes and the teardown paths.
+ Rebuild and install, then start Listening with the paired dongle and
  check the log has no `did not start` and no `pairing_error_write`.


== Acceptance

+ With a paired dongle, Listen logs `dongle protocol version` then a clean
  start; no `writeCharacteristic did not start`, no pairing error.
+ Speaking immediately after Starting types as soon as the link publishes
  Linked; the segment is not lost.
+ A dongle that is not ready leaves the session waiting, not failing.
+ just android-test, just android-check and just check are green.


== Non-goals

- Reworking the dongle's bond state machine: if the Ping is refused after
  this fix, the bond is genuinely desynced and Forget/SW1 is the repair.
- Retrying a refused write inside `writeBlocking`: the callers already
  retry on the next drain, and a blocked latch is the failure to surface.


== Files

- android/app/src/main/java/com/blustroke/app/DongleLink.kt


== Risks

- `forgetDirect` and `connectLink` now treat a mid-handshake link as not
  linked and may reconnect it; that costs a connection but not correctness.
- `ready` must be cleared on every path that drops the GATT connection, or
  a dead link would still accept writes.


== Outcome

- Commit 66d53d3 (the readiness flag), with the outdatty `android-build`
  re-confirmation; fixes the regression from 0906227.
- `DongleLink.ready` joins `isLinked()`, set only at the two `Linked`
  publishes and cleared on `connectTo`/`closeGatt`/disconnect/`close`/`fail`;
  the sender now waits for the handshake and the `Linked` catch-up send types
  the current segment when it lands.
- On the Honor with the paired dongle: Listen logged the model line, service
  discovery and `dongle protocol version 4`, then the mic with no
  `writeCharacteristic did not start` and no pairing error, and the chip read
  Linked while dictating. `just android-test`, `just android-check`,
  `just check` and `just fix-check` are green.
