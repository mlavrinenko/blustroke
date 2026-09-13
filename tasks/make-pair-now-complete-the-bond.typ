#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "make Pair now complete the bond",
  priority: 6,
  tags: ("android",),
  status: done(2026, 9, 13),
)

== Repro

On a phone with no bond: open Settings -> Pairing, hold SW1, tap "Pair now".
The log never shows the system pairing dialog and the link stays
`Linked(bonded=false)`; the first later write is refused.


== AS-IS

`DictationController.pair()` only calls `screenLink().connect()`
(`DictationController.kt:457`), and `connectTo` returns as soon as the
services and version are read (`DongleLink.kt:395`). `createBond()` lives
only in `requestPairing()` (`DongleLink.kt:410`), reached only from `send()`
after a refused write (`DongleLink.kt:134`). So "Pair now" leaves an
unencrypted link and a fresh phone only pairs once something is sent.


== TO-BE

`DictationController.pair()` runs a new `connectPairing()`: it connects and,
for a peer the phone has no bond to, runs the SW1 pairing flow (publishing
`LinkState.Pairing`) before returning, so the button completes the bond with no
send. Ordinary `connect()` keeps the lazy path: an unbonded link is returned
and the first refused write pairs and retries once, exactly as today.


== Plan

+ Split `connect()` into `connect(ensureBond)`; `connect()` stays lazy and
  `connectPairing()` runs `ensureBonded()` after a ready link.
+ `ensureBonded()` reuses `requestPairing()`, so there is one pairing routine.
+ Point `DictationController.pair()` at `connectPairing()`.
+ On a fresh phone, Pair now + held SW1 must log Pairing then
  Linked(bonded=true) with no send.
+ Re-run the wrapped `sendcommand` to confirm the lazy path is unchanged.


== Acceptance

+ With no bond and SW1 held, "Pair now" completes the bond (system dialog,
  then `Linked(bonded=true)`) without any send.
+ A bonded "Pair now" returns without entering `LinkState.Pairing`, and an
  ordinary sender's lazy path is unchanged.
+ The wrapped `sendcommand` still fires, and a refused write still pairs and
+ retries once.


== Non-goals

- Repairing a stale bond whose key no longer matches; that stays a user
  Forget plus a dongle long-press.


== Files

- android/app/src/main/java/com/blustroke/app/DongleLink.kt
- android/README.md


== Risks

- Pairing now happens while the freshly connected link is live, rather than
  after the dongle drops a refused write, so the sequencing differs from the
  verified probe and must be re-checked on hardware.
- `connectPairing()` blocks up to the bond timeout when SW1 is not held; the
  Pairing state explains it, and only the explicit Pair now waits.


== Progress

2026-09-13: landed and hardware-verified on the Honor. With the phone and the
dongle both unbonded, tapping Pair now alone moved the link
`Linked(bonded=false)` -> `Pairing` ("pairing required; hold SW1") ->
`bonded; reconnecting` -> `Linked(bonded=true)`, with no send and the system
LE bond present. With the bond already there, Pair now reconnects without
entering Pairing, and the wrapped `sendcommand` still logs `command-1`.
`just android-test` and `just check` green.

