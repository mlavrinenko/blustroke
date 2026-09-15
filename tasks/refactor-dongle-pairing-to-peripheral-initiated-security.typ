#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Refactor dongle pairing to peripheral-initiated security",
  priority: 8,
  tags: ("android", "firmware"),
  status: done(
    2026,
    9,
    16,
  )[shipped as window-gated createBond with the dongle as bond authority; on-device verified: one dialog then Linked, no-SW1 window timeout with a disarmed dongle and no dialog, Forget clears and re-pair needs SW1; gates green; UI reworked from the clone survey],
)

== AS-IS

Pairing is central-initiated: the app calls `BluetoothDevice.createBond()`
after a 6 s lead sleep (`DongleLink.kt` PAIR_LEAD_MS), retries it every
2.5 s, and watches for a stuck BOND_BONDING for 20 s. Android sets
BOND_BONDED after any SMP success, even when the dongle was not bondable
at PairingRequest arrival and stored nothing (trouble-host 0.8.0 samples
its AuthReq from the live `bonding_flag()` then, `pairing/peripheral.rs:512`),
so the app shows "Bonded" and the first write fails with GATT 133. The
`Bonded` label reads `BluetoothDevice.bondState`; a stale one-sided record
can only be removed in system settings. Firmware asks for security at
connect whenever any bond exists (`ble/mod.rs:115-117`), bondable only
while SW1 is held (`pairing_window`), and treats
`PairingComplete { bond: None }` as a no-op.


== TO-BE

The dongle owns the bond, the app starts the fresh pairing. The dongle
speaks one state characteristic (`...b7e4`, read+notify) whose value is the
only source of the app's bond label, plus a control characteristic
(`...b7e5`, write) with DISARM, RESUME and ARM. The app never sleeps and
never retries: it arms, waits for SW1 to open the window (`01`), and calls
`createBond()` once while the window is open, so Android shows its single
system dialog with no consent step stacked on top. A peripheral Security
Request is used only to resume a stored bond, on connect or on the app's
RESUME. An unused ARM expires after 60 s and an unpaired window after
30 s; bondable stays latched for the attempt because the peer samples the
bonding bit at PairingRequest arrival. `PROTOCOL_VERSION` goes 3 -> 4;
<= 3 dongles still dictate but Pair says to update. Long-press clear and
option 0x07 are unchanged.


== Plan

+ Add the two characteristics and version 4 to `proto` and the Kotlin
  mirror, with vectors; add `PairingStatus` and `PairingCommand` enums.
+ Firmware: fold `pairing_window` into `gatt_events_task`; implement the
  tick (open, arm deadline, window expiry, latch, state derivation); store
  on `PairingComplete { Some }`; set PAIRED_NO_BOND only when
  `PairingComplete { None }` arrives and `!is_bonded_peer()` (the resume
  path emits the same event); gate RX writes on `!paired_no_bond`. No
  fresh-pair Security Request and no watchdog disconnect: the window
  closes, and Android's own bond cap ends an attempt that goes nowhere.
+ App: replace the pair/reconnect flows in `DongleLink.kt` with the
  subscribe -> read -> follow state machine and per-state deadlines; one
  `createBond()` call on `01`; DISARM on every failure and cancel; delete
  every timing constant and retry; publish `Linked` only after the dongle
  reports bonded and serves a probe write; failures are `UiText` resources
  with a next step and a `Settings.ACTION_BLUETOOTH_SETTINGS` action when
  the phone still holds a record.
+ UI: the Pairing card shows a spinner, one instruction, the 30 s window
  countdown and Cancel; button labels follow what the dongle knows
  (Connect, Pair, Try again, Reconnect); Forget asks for confirmation;
  copy comes from the best of the Gadgetbridge/InfiniTime, AOSP Settings
  and Nordic/bluez surveys.
+ Tests: proto golden vectors and Kotlin mirror; pure-mapping app tests
  (nouns, countdown, progress); `just firmware-clippy`.
+ Device (verified with logs): one dialog then `Linked`; no-SW1 window
  timeout with no dialog and a disarmed dongle; Forget clears and re-pair
  needs SW1.
+ Reference docs: `just references` pins the cited Core 6.2, Zephyr 3.7 and
  Nordic dongle pages under `var/reference/`, indexed by
  `docs/references.md`.
+ Docs in the same change: `docs/firmware.md`, `android/README.md`,
  `CHANGELOG.md`, `ROADMAP.md` (line-neutral), then `just outdatty-update`.


== Acceptance

+ Hold SW1, tap Pair: bonds in a few seconds with exactly one Android
  dialog, release, dictation types.
+ Tap Pair without SW1: the window never opens, no dialog appears, the UI
  never says Bonded, and the flow ends with a "hold SW1" message; a later
  SW1 press does nothing because the app disarmed the dongle.
+ A stale or phantom phone record either pairs (phantom) or fails with
  "unpair blustroke in system Bluetooth settings"; no BOND_BONDING wedge.
+ Forget (0x07) still clears the dongle with green blinks and the old bond
  is rejected; re-pairing needs SW1.
+ No PAIR_LEAD sleep, no createBond retry loop, no BOND_STUCK detector;
  `just check`, `just android-test`, `just firmware-clippy` green.


== Invariants

- Dictation writes stay gated on `is_bonded_peer() && encrypted()`; a peer
  that paired without storing a bond must never write.
- Clear-bond stays byte-for-byte the same on the wire (0x07, three green
  blinks) and keeps working from both the app and the SW1 long press.
- Version gating stays: a <= 3 dongle keeps dictating; only its Pair
  affordance is refused.
- Host-side `just dongle-bond` (BlueZ, central-initiated, SW1 held) keeps
  working without an arm command.
- No Bluetooth address, ADB serial, USB serial or bond material is logged or
  committed; `just privacy-check` and `just secrets-check` stay green.


== Non-goals

- Changing the host-side `just dongle-bond` flow (BlueZ still pairs with
  SW1 held).
- MITM-authenticated pairing; LESC Just Works is deliberate and documented.
- More than one stored bond.


== Files

- proto/src/lib.rs, proto/src/frame.rs, proto/testdata/vectors.txt
- android/proto/src/main/kotlin/com/blustroke/proto/Frame.kt
- firmware/src/ble/{mod,pairing,gatt}.rs
- android/app/src/main/java/com/blustroke/app/{DongleLink,DictationController,ProtocolCompatibility,LinkState,PairingStatus}.kt
- android/app/src/main/res/values{,-ru,-zh-rCN}/strings.xml, Justfile, docs/references.md
- android/app/src/main/java/com/blustroke/app/ui/{settings/SettingsScreen,settings/Pairing,dictate/DictateState}.kt
- docs/firmware.md, android/README.md, CHANGELOG.md, ROADMAP.md


== Risks

- A dongle-initiated Security Request cost two confirmations on the Honor
  ROM (a pre-pair consent plus the Just Works consent inside pairing);
  central `createBond` inside the window is the single-dialog path, which
  the device confirmed.
- A real-key stale phone record makes `createBond()` return false (already
  bonded); the app reports "unpair in settings" instead of retrying.
- The state characteristic is readable by any peer; it exposes only whether
  a bond exists, never an address or key material.

