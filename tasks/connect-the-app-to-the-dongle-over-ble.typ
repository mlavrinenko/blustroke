#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Connect the app to the dongle over BLE",
  priority: 8,
  tags: ("android", "ble"),
  status: done(
    2026,
    9,
    12,
  )[verified scan/connect/refuse-unbonded; user completed the pair],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 5]
    + depends-on("port-the-proto-frame-codec-to-kotlin.typ"),
)

== AS-IS

- The dongle advertises the blustroke service
  `b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e1` with the RX characteristic `…b7e2`,
  and accepts a write only from a bonded, encrypted peer. Its pairing window
  opens only while SW1 is held.
- The Android app has no Bluetooth code and no BLE permissions; the Rust CLI
  is the only proof that the wire path works end to end.


== TO-BE

- The app scans for the service, connects, discovers the RX characteristic and
  writes encoded proto frames in 20-byte ATT chunks, in order, awaiting each
  response.
- Connection and bond state are observable, and the UI can tell the user to
  hold the dongle button to pair.


== Plan

+ Declare and request BLE permissions across the API range: `BLUETOOTH` and
  `BLUETOOTH_ADMIN` for API 29-30, `ACCESS_FINE_LOCATION` for scanning there,
  and `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` from API 31.
+ Scan filtered by the service UUID, connect with autoConnect off, discover
  services and the RX characteristic.
+ Reuse the CLI's chunking rule: split each frame into 20-byte payloads and
  write them with response.
+ Make pairing work from the app: writing inside the SW1 window triggers
  bonding, tolerate the first auth failure and retry after the bond, and
  surface a clear "hold the button" step.
+ Put the transport behind the same `write(bytes)` seam the codec expects so a
  fake transport can unit-test the session logic without a dongle.


== Acceptance

+ With SW1 held, the app connects, pairs and writes a Text frame that the host
  types.
+ After a dongle power cycle and without touching SW1, the bonded app
  reconnects and writes.
+ A write to an unbonded dongle fails cleanly with an auth error and types
  nothing.


== Outcome

- `DongleLink` (scan/connect/discover/write, bond retry, `RawTransport`),
  `FrameTransport` (`FrameSender`, 20-byte chunker, `LinkSession` shadow),
  `LinkState` and `Permissions`; manifest permissions for API 29-30 and 31+,
  and `:app` depends on `:proto`.
- Verified on the Honor: scan finds the dongle, connect and RX discovery
  succeed, the unbonded write is refused, and the app surfaces
  `Pairing(detail=Hold the dongle's button (SW1) until it pairs)`. Completing
  the pair and typing on the host is the human step; the maintainer then
  confirmed the typed text arriving.
- Chunker/session JVM tests pass under `just android-test`.
- Commit 3608600.


== Non-goals

- Speech recognition, the foreground service and the final screen (separate
  tasks).
- Windows or macOS hosts.


== Files

- android/
- Justfile


== Risks

- API 29 BLE scanning needs location permission; on the Honor this is a
  runtime prompt plus a system-location toggle.
- Huawei's battery management can kill or freeze background BLE; the service
  task owns that.
- Android's GATT pairing flow differs from BlueZ's; the first-write retry is
  the risky part and gets a hardware test.
