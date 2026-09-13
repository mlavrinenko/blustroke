#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Make pairing reliable",
  priority: 8,
  tags: ("android", "firmware"),
  status: done(
    2026,
    9,
    13,
  )[items 1-3 and 5 verified on the Honor (Settings->Listen, cold from Dictate, drop+Reconnect, one GATT owner); item 4 implemented but not induced, since creating a stale bond would evict the phone's],
)

== AS-IS

Pairing succeeds in Settings and then fails as soon as dictation starts, with
no way to repeat it without force-stopping the app. Two links compete for one
peripheral.

The screen keeps a live GATT link in `DictationController.link` after "Pair
now" (`DictationController.kt:787`), and `startListening()`
(`DictationController.kt:433`) starts `DictationService` without closing it.
The service's `connectLink()` (`DictationService.kt:413-428`) then builds a
second `DongleLink`; its `device` is null, so `connect()` scans
(`DongleLink.kt:130-134`) — but a connected phone stops the dongle
advertising (`docs/firmware.md:85`), so the scan times out at 15 s and the
service link is dead while the recognizer keeps running. The retry reuses the
cached screen link, skips the scan, and `ensureBonded()` (`DongleLink.kt:450`)
trusts Android's cached `bondState`, so the SW1 window is never re-opened and
the attempt times out again. Nothing verifies an actually encrypted link
before the UI says "bonded".

Observed on the Honor BMH-AN10: Pair in Settings shows linked/bonded, Listen
shows Searching then No link, the transcript grows in the app while the host
receives nothing, and a later Pair fails after about ten seconds.


== TO-BE

One link owner at a time. Starting dictation closes the screen's link and the
service owns the connection; stopping dictation returns it. "Bonded" means a
link that has actually carried an encrypted write, not just a cached
`BluetoothDevice.bondState`, and an auth failure drops back into the SW1 flow
instead of timing out silently. Pair then Listen then type works from any
prior UI state, and repeating Pair after a drop re-opens the window.


== Plan

+ Reproduce with `adb logcat -s BlustrokeLink BlustrokeService BlustrokeProbe`
  and confirm the service scan timeout fires while the screen link still holds
  the connection.
+ Give the link one owner: close `DictationController.link` in
  `startListening()` and hand the connection to the service (or pass a
  builder), rebuilding the screen link when dictation returns.
+ Track whether the live link is encrypted (or that a write succeeded) and
  stop short-circuiting `ensureBonded()` on cached `bondState`; on any auth
  failure run the SW1 flow.
+ Log the GATT status and scan/connect timeout and map them to a
  user-actionable message instead of a bare "no link".
+ Verify on the Honor: pair in Settings then Listen; pair cold from Dictate
  without visiting Settings; repeat Pair after a forced disconnect; power
  cycle the dongle.


== Acceptance

+ After pairing in Settings, pressing Listen types on the host with no app
  restart.
+ Pairing cold from the Dictate tab, without visiting Settings, works.
+ A dropped link is re-paired through the SW1 flow without force-stopping the
  app.
+ A refused write on an OS-bonded link clears the bonded claim and tells the
  user to Forget the phone's side; the app never retries a stale bond in a
  loop. Android exposes no public bond-removal API, so the re-pair itself
  stays a user action.
+ The log shows one GATT owner per connection, never a concurrent screen and
  service connect.


== Non-goals

- Changing the firmware security model or multi-bond support.
- An in-app diagnostic UI beyond honest log lines.


== Files

- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DongleLink.kt
- android/app/src/main/java/com/blustroke/app/LinkState.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/java/com/blustroke/app/ui/dictate/


== Risks

- The diagnosis above is a hypothesis from reading; the logcat trace decides
  whether the drop is the double owner or the dongle losing its stored bond.
- Concurrent sessions have been committing to these files; re-read before
  editing.

== Progress

- 2026-09-13: the screen/service handoff is fixed and verified on the Honor.
  `startListening()` closes the screen's link before the service scans, and a
  closed `DongleLink` ignores late callbacks. Verified on hardware first: with
  the screen link up `just dongle-scan` reports the dongle not advertising;
  force-stopping the app brings it back. `adb` also joined the default shell.
- 2026-09-13: cold pairing from the Dictate tab crashed the process.
  `LinkSession.start()` sent `Reset` through a just-reconnected link, the write
  failed with GATT status 133, and the `IOException` escaped `ensureSession()`
  — called outside `runCatching` in `drain()` — on the sender thread, where an
  uncaught exception kills the process. `drain()` now contains `ensureSession()`
  and a failed `start()` is logged and left for the next snapshot to retry.
- 2026-09-13: verified on the Honor. Pair in Settings then Listen works; cold
  pairing from Dictate works; a dongle power cycle resumes the bond silently; a
  link drop with Reconnect recovers; `adb logcat` shows one service connect per
  Listen; and the ten-minute screen-off soak passed. A stale bond now fails
  loudly with "forget the dongle in Bluetooth settings, then hold SW1" instead
  of looping while claiming bonded. Reconnect still clears the app transcript,
  filed as `keep-the-transcript-across-a-reconnect`.

