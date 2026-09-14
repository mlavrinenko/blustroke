#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Keep the transcript across a reconnect",
  priority: 5,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    14,
  )[A link-only Reconnect carries the transcript and types nothing at the host; a profile switch and Clear still start fresh. The forced-disconnect device check waits on the maintainer.],
  links: related(
    "make-pairing-reliable.typ",
  )[observed while verifying reconnect recovery],
)

== AS-IS

Pressing Reconnect in Dictate while listening sends `ACTION_RESTART`, and
`restartListening` rebuilds the reader and sender through `startListening()`,
which resets `DictationBus.text` to "". The text already typed on the host
stays, but the on-screen transcript empties — so after a link drop the phrase
dictated during the outage appears on the PC and then vanishes from the app.


== TO-BE

A link-only restart preserves the transcript: the reader and sender are
rebuilt, but the recognized text and the segment boundary survive, so the
user sees the same session before and after a reconnect. Only an explicit
Clear, or a profile switch to a different model, starts a new transcript.


== Plan

+ Separate a link restart from a session restart in `restartListening`: carry
  the display text and the committed segments across when only `freshLink`
  changed.
+ Re-seed the recognizer's display from the surviving text instead of the
  empty default; keep the sender's shadow aligned so the host is not retyped.
+ JVM-test the restart decision if it can be lifted out of the service;
  otherwise verify on the Honor with a forced disconnect and Reconnect.


== Acceptance

+ After a link drop and Reconnect, the transcript still shows what was said
  during the outage, and the host text is unchanged.
+ Clear still empties the transcript.
+ A profile or model switch still starts a fresh transcript.


== Outcome

- Commits 6b9a5d1 (the carry and the recognizer seed), 3664124 (the guide and
  outdatty).
- A link-only restart (`EXTRA_FRESH_LINK`) carries `DictationBus.text` across:
  `RestartCarry.of` keeps it for a reconnect and drops it for a profile or
  model switch, `startListening` seeds the rebuilt recognizer through
  `SherpaSession.seed` as committed text, and `restartListening` clears
  `latestSegment` and `finalizedSegments`, so the next utterance opens a new
  segment after the surviving transcript and the host is not retyped. Clear
  still empties the transcript; a profile or model switch still starts fresh.
- `RestartCarryTest` (4 tests) pins the decision without the service;
  `just android-test`, `just lint-kotlin`, `just android-compile` and
  `just fix-check` green. `SherpaSession.kt` joins the Files list: the seed
  lives where the recognizer text lives.
- The forced-disconnect check on the Honor (transcript survives, host text
  unchanged) waits on the maintainer.


== Non-goals

- Changing how the host is healed after a drop; that is
  `recover-a-lost-non-us-plan-on-reconnect`.


== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt


== Risks

- A restarted recognizer can re-emit overlapping text; the existing snapshot
  diff should absorb it, but check for duplication on the host.

