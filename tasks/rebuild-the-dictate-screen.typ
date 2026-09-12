#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild the Dictate screen",
  priority: 8,
  tags: ("android", "ui"),
  status: done(2026, 9, 12)[Dictate screen rebuilt and verified on the Honor],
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


== Outcome

- Commits 4ee1e47 (publish live metrics), f0a681e (screen rebuild), 4716c6b
  (onNewIntent extras), 6c35b0f (docs).
- `ui/dictate/DictateState.kt` holds the pure mapping: chip precedence
  (`No dongle` → `Searching` → `No link` → `Old firmware` → `No model` →
  `Linked`), the verb (`Listen`/`Starting`/`Listening`), follow within 150 px
  inclusive, the pill only when not following and words were added, and the
  Copy toast only below SDK 33. `DictateStateTest` covers it.
- `DictationBus.State` gained a `Metrics` value published by the service with
  an Android-free `SessionMetrics`, because the sheet needs live RTF, peak RSS
  and partial latency; the task's risk allowed the small state change.
- Verified on the Honor: the row works, the transcript updates live, scrolling
  up paused the follow and showed `Jump to latest (23)`, the sheet showed
  link, bond, model, firmware v1, RTF 0.997, peak RSS 530 MB and 97 ms partial
  latency, and Stop returned to idle and cleared the transcript. The sheet's
  Reconnect compiled but was not tapped; the spoken typing test remains the
  maintainer's.


== Non-goals
- The keycap toolbar, which is its own task.
- Editing the transcript; corrections remain the dongle's job.

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/

== Risks

- The current state is spread between `DictationBus`, `LinkState` and the
  service; the noun/verb split may need a small state-model change.
