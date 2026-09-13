#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the session restart when a profile switches",
  priority: 7,
  tags: ("android",),
  status: done(2026, 9, 13),
)

== AS-IS

A profile switch sent `ACTION_STOP` and `ACTION_START` as two racing intents.
A stop that reached a service whose worker was already gone early-returned
without clearing a listening-shaped state, so the screen could stay on
Listening with no recognizer, and every later stop was a no-op. The restart
also dropped the BLE link, so a switch re-scanned and reconnected, which
sometimes failed.


== TO-BE

One `ACTION_RESTART` intent rebuilds a live session in place: the reader and
the sender are replaced, the recognizer and the typing session are rebuilt
with the new profile, and the dongle link is kept unless a reconnect was
asked for. A stop always ends in a truthful state, even when the worker has
already exited.


== Plan

+ Add `ACTION_RESTART` (with a fresh-link extra for Reconnect) to the
+ service, handled on the main thread as teardown plus start.
+ Make `stopListening()` publish Idle when the worker is already gone, while
+ leaving an error state alone.
+ Reuse a linked DongleLink in `connectLink()`; send the new action from the
+ controller's `restartSession()` and from `reconnect()`.
+ Device check: switch profiles while listening, then stop and start again.


== Acceptance

+ Switching profiles while listening keeps the dongle link and speech fills
+ the transcript without a reconnect.
+ Listen always returns to Idle when pressed, in every phase.
+ Reconnect still drops and rebuilds the link on request.


== Outcome

- One `ACTION_RESTART` intent (with a fresh-link extra for Reconnect) rebuilds
  the reader and sender in place; a stop always ends in a truthful state and a
  linked dongle is reused (bb087c7).
- Verified on the host: switching profiles while listening keeps the link and
  speech fills the transcript, and Listen and Stop behave. User-confirmed on
  2026-09-13.

== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt


== Risks

- A worker that does not stop within the join timeout leaves the session
- stopped with an error rather than starting a second reader; that is
- deliberate, and the screen offers Listen again.


== Progress

- Root cause: STOP and START were two racing intents; a stop whose worker had
  already exited returned without clearing a listening-shaped state, so the
  screen stayed on Listening with no recognizer and every later stop did
  nothing.
- Fix: one `ACTION_RESTART` intent rebuilds the reader and the sender in
  place, a stop always ends in a truthful state, and the dongle link survives
  a switch unless Reconnect asks for a fresh one (bb087c7).
- Host retest pending: switch profiles while listening, then stop and start
  again.
