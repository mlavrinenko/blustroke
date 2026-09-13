#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "make pairing prompt only once",
  priority: 6,
  tags: ("android", "firmware"),
  status: done(2026, 9, 13),
)

== Repro

With the dongle holding a stored bond and the phone unbonded, hold SW1 and tap
Pair now (or let a send be refused). The system pairing dialog opens, you
confirm it, and a second pairing dialog opens; only the second confirmation
completes pairing. `am_on_start_called` for `BluetoothPairingDialog` fires
twice. Removing the app's `createBond()` did not change the count, so the two
requests both come from the dongle.


== AS-IS

The firmware asks for security twice at connection setup. `run_gatt` sends
`request_security()` when a stored bond exists
(`firmware/src/ble/mod.rs:107`), and `pairing_window`'s first `set_window`
sends it again when SW1 is already held
(`firmware/src/ble/pairing.rs:138`). Android turns each into a
`PAIRING_REQUEST`, so a held button with a stored bond shows two dialogs. The
app's `requestPairing()` also calls `createBond()`, a third possible initiator.


== TO-BE

One initiator. The app's `createBond()` drives the bond; the firmware's pairing
window only flips `bondable` and never requests security while the button is
down, and the connect path requests only for a stored bond with the window
closed (resumption). A fresh pair shows one dialog; a returning bonded peer
resumes silently.


== Plan

+ Remove the `request_security()` call from `set_window`; it keeps only
  `set_bondable`.
+ Gate the connect-path request on `load_bond().is_some() && !button.is_low()`,
  so it never doubles the window.
+ Keep `createBond()` in `DongleLink.requestPairing()`, and `connectPairing()`
  as the Pair now entry point.
+ Flash the firmware and count `BluetoothPairingDialog` starts for a fresh
  pair: one, then `Linked(bonded=true)`.
+ Re-check the wrapped `sendcommand` and a bonded reconnect.


== Acceptance

+ A fresh pair shows exactly one system pairing dialog and bonds on that one
+ confirmation.
+ Pair now still completes an unbonded peer, and the wrapped `sendcommand`
+ still fires.
+ A returning bonded peer resumes encryption without a dialog, and a refused
+ write still pairs and retries once.


== Non-goals

- More than one bond; the single-bond model is unchanged.
- Matching the stored bond's identity before resuming; the button gate is
  enough.


== Files

- firmware/src/ble/pairing.rs
- firmware/src/ble/mod.rs
- android/app/src/main/java/com/blustroke/app/DongleLink.kt
- docs/firmware.md
- CHANGELOG.md


== Risks

- A bonded peer that reconnects while SW1 is held will not resume until the
  button is released, because the connect-path request is skipped then; the
  app reports the failure and retrying without the button works.
- The app is now the only pairing initiator, so a generic central that never
  calls `createBond` relies on the firmware's connect-path request; that
  request is unchanged for a stored bond with the window closed.


== Progress

2026-09-13: landed and hardware-verified. After flashing the firmware and
clearing both bonds, a fresh pair produced exactly one
`am_on_start_called.*BluetoothPairingDialog` and reached
`Linked(bonded=true)`, with the app the only initiator and no second prompt.
`just android-test`, `just check` and `just fix-check` green.
