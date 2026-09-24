#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Hold one dongle link outside the dictation session",
  priority: 7,
  tags: ("android", "ble"),
  status: done(2026, 9, 24)[landed in e77cd78; verified on the Honor],
)

== AS-IS

- `DictationController` keeps a transient `DongleLink` for idle sends
  (`screenLink()`, `DictationController.kt:1295`), while `DictationService`
  builds its own per session (`connectLink`, `DictationService.kt:1023`).
- Starting Listen closes the screen link first (`DictationController.kt:884`)
  because the dongle advertises only while unconnected; stopping closes the
  service link (`DictationService.kt:415`). Every handoff costs a fresh scan
  and the link state has two publishers.


== TO-BE

- One `DongleLink` lives in a keeper outside the service and publishes
  `LinkState` to `DictationBus`; the controller and the service borrow it.
  Start and stop never close or rebuild it; only an explicit disconnect does.


== Plan

+ Add the keeper with `connect()`, `disconnect()`, `link()` and one bus
  publication; unit-test its pure decisions over a fake transport
  (`just android test`).
+ Point pairing, forget, reconnect and the idle chord and command paths at
  the keeper; delete the second ownership behind `screenLink()`.
+ Make the service adopt the keeper's link instead of connecting its own;
  drop the close calls in the start and stop paths
  (`DictationController.kt:884`, `DictationService.kt:415`).
+ Device check with the Honor and the dongle: Listen does not rescan, Stop
  keeps the link, idle and in-session sends share one link
  (`just android logs`).
+ Preserve the typing rule across the handoff: a segment that began while the
  link was down never types, even if an explicit link-on lands inside it, and
  typing starts with the next segment; a drop-and-return still resends a
  segment that was already typing (`just android test`).
+ `just check` and `just android check`.


== Acceptance

+ With the dongle linked, starting and stopping Listen shows one scan in the
  logs and no second connect.
+ Chord sends work with Listen off and on through the same link.
+ Tapping the pill on mid-phrase leaves that phrase off the host and types the
  next one; a drop and return during typing heals the phrase.
+ `rg 'link\?\.close\(\)' android/app/src/main` shows only the explicit
  disconnect.


== Invariants

- Pairing stays dongle-driven: the SW1 window, one `createBond()`,
  bonded-only writes, no bond retries.
- `DongleLink` keeps the app context, and a closed link's late callbacks
  still cannot publish over its replacement.


== Non-goals

- The Dictate UI, which is its own child.
- Background or out-of-app link lifetime.


== Files

- android/app/src/main/java/com/blustroke/app/DongleLink.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/


== Risks

- The keeper is shared by the activity and the service: it must be
  process-scoped and must not leak the activity.
- The service's sender thread and the keeper's write path need one writer per
  send.

