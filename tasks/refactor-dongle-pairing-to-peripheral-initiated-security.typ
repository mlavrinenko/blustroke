#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Refactor dongle pairing to peripheral-initiated security",
  priority: 8,
  tags: ("android", "firmware"),
  status: wip(
    2026,
    9,
    15,
  )[fresh pairing now runs createBond inside the SW1 window (one dialog), the dongle only resumes stored bonds; pairing card counts the window down, Cancel disarms, failures carry localized copy and a settings action],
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

The dongle owns pairing. It speaks one new state characteristic
(`...b7e4`, read+notify) whose value is the only source of the app's bond
label, plus a control characteristic (`...b7e5`, write) with three
commands: DISARM, RESUME, ARM_PAIRING. The app never calls `createBond()`
and never sleeps: it connects, reads and subscribes, arms the next fresh
attempt, and follows notifications. A fresh pairing starts only on an SW1
press while armed; a request already sent keeps bondable latched until it
resolves or 30 s, because the peer samples the bonding bit at
PairingRequest arrival. `PROTOCOL_VERSION` goes 3 -> 4; <= 3 dongles still
dictate but Pair says to update. Long-press clear and option 0x07 are
unchanged.


== Plan

+ Add the two characteristics and version 4 to `proto` and the Kotlin
  mirror, with vectors; add `PairingStatus` and `PairingCommand` enums.
+ Firmware: fold `pairing_window` into `gatt_events_task`; implement the
  tick (open, arm, request, latch, watchdog) and the state derivation;
  store on `PairingComplete { Some }`; set PAIRED_NO_BOND only when
  `PairingComplete { None }` arrives and `!is_bonded_peer()` (the resume
  path emits the same event); disconnect at the 30 s attempt timeout since
  trouble's sticky `smp_timeout` makes the link deaf and emits no failure;
  gate RX writes on `!paired_no_bond`.
+ App: replace the pair/reconnect flows in `DongleLink.kt` with the READ ->
  SUBSCRIBE -> ARM -> notify state machine and per-state deadlines; delete
  createBond/awaitBond/proveBond-as-bond-source and the four timing
  constants; wire `LinkState`/`PairingStatus` through `DictationController`
  and the settings/dictate UI; offer `Settings.ACTION_BLUETOOTH_SETTINGS`
  when a failed attempt happens while `bondState == BONDED`.
+ Tests: proto golden vectors and Kotlin mirror; app unit tests for the
  state machine transitions and the noun mapping; firmware unit tests where
  the tick logic can be factored.
+ Device: reflash, unpair the phone, then run the four acceptance flows
  with `adb logcat -s BlustrokeProbe BlustrokeLink BlustrokeService`; then
  `just check`, `just android-test`, `just firmware-clippy`.
+ Docs last, in the same change: `docs/firmware.md`, `android/README.md`,
  `CHANGELOG.md`, `ROADMAP.md` (line-neutral), then `just outdatty-update`.


== Acceptance

+ Hold SW1, tap Pair: bonds in a few seconds with exactly one Android
  dialog, release, dictation types.
+ Tap Pair without SW1: no Security Request is sent, no dialog appears,
  the UI never says Bonded, and the flow ends with a "hold SW1" message.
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
- android/app/src/main/java/com/blustroke/app/{DongleLink,DictationController,ProtocolCompatibility}.kt
- android/app/src/main/java/com/blustroke/app/ui/{settings/SettingsScreen,settings/Pairing,dictate/DictateState}.kt
- docs/firmware.md, android/README.md, CHANGELOG.md, ROADMAP.md


== Risks

- The Honor ROM's consent step for a peripheral Security Request is
  verified in AOSP 13-15 source but only observable on the device; if the
  ROM silently drops the request, the app reports "hold SW1" and the design
  needs a fallback.
- A real-key stale phone record makes the dongle fail the LTK lookup and
  disconnect with AuthenticationFailure; the app must treat that as
  "unpair in settings", not as a retry loop.
- The state characteristic is readable by any peer; it exposes only whether
  a bond exists, never an address or key material.

