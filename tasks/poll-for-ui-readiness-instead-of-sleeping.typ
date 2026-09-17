#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Poll for UI readiness instead of sleeping",
  priority: 4,
  tags: ("android", "tooling"),
  status: accepted(2026, 9, 18),
  links: related(
    "add-a-headless-emulator-screenshot-loop.typ",
  )[same screenshot loop],
)

== AS-IS

The script waits with unconditional sleeps: 3s after `am start` and 1s after
each tap, about 5-6s per run, sometimes capturing before the screen settles
and sometimes sleeping after it already has.


== TO-BE

Waits are tied to the condition they need: the app window in focus before the
overlay check, and the tapped destination selected before `screencap`, with a
bounded timeout that fails loudly.


== Plan

- Poll `dumpsys window` for the focused app window instead of the fixed 3s.
- Poll the destination node's selected state after each tap instead of the
  fixed 1s.
- Keep a timeout on both polls, and a short settle only if frames lag.


== Acceptance

- No unconditional sleep precedes a capture, and the three PNGs still show
  their destination.
- A UI that never settles fails with a message instead of a wrong screenshot.
- The warm run is faster than the 51s baseline.


== Non-goals

- none

== Files

- scripts/android-screens.sh


== Risks

- The selected flag can trail the rendered frame by a frame or two; a short
  bounded settle covers it without reintroducing the fixed sleep.

