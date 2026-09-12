#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild the Dictate screen",
  priority: 8,
  tags: ("android", "ui"),
  status: wip(2026, 9, 12)[rebuilding the Dictate screen],
  links: related(
    "redesign-the-phone-app.typ",
  )[implements]
    + depends-on("stand-up-the-compose-shell-and-design-tokens.typ"),
)

== AS-IS

- The temporary screen shows a status line, a plain transcript and separate
  unstyled rows for listening, copying and model state.

== TO-BE

- The prototype's Dictate screen: one row with the status chip (noun: Linked /
  Searching / No dongle / No link / Old firmware / No model), the Listen
  control (verb: Listen / Listening / Starting / Paused) and an icon-only Copy.
- A full-height transcript that follows the bottom only while the user is
  already there, with a "Jump to latest (n)" pill otherwise.
- Tapping the chip opens a scrollable metrics sheet capped at half the height:
  link, bond, engine/model, firmware protocol version, RTF, peak RSS, partial
  latency and Reconnect.

== Plan

+ Build the Dictate composables from `LinkState`, `DictationBus` and
  `ProtocolCompatibility`; collect the existing state rather than adding a
  second source of truth.
+ Implement stick-to-bottom with a buffer and the jump pill, and keep the
  transcript read-only.
+ Render the metrics sheet from the values the service already publishes.
+ Make Copy an icon with an accessible name; skip the app's own confirmation on
  API 33+ where the platform shows one.
+ Re-add the adb test extras through `onNewIntent` so `autolisten`,
  `sendchord` and `selftest` re-fire without a force-stop.

== Acceptance

+ Speaking types into the host exactly as today.
+ Scrolling up stops the follow and shows the pill; returning to the bottom
+ resumes it.
+ The sheet shows live link, model and metric values.
+ The chip and the Listen control never show the same word.
+ `just android-test` and `just check` are green.

== Non-goals

- The keycap toolbar, which is its own task.
- Editing the transcript; corrections remain the dongle's job.

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/

== Risks

- The current state is spread between `DictationBus`, `LinkState` and the
  service; the noun/verb split may need a small state-model change.
