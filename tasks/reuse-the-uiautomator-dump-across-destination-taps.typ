#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Reuse the uiautomator dump across destination taps",
  priority: 4,
  tags: ("android", "tooling"),
  status: done(2026, 9, 18)[landed in 2dc6fc0],
  links: related(
    "add-a-headless-emulator-screenshot-loop.typ",
  )[same screenshot loop],
)

== AS-IS

`tap_text` runs a full `uiautomator dump` before every tap: four dumps per
run at 2.5-3.5s each (~11s), although the bottom bar and its labels do not
move between destinations.


== TO-BE

One dump resolves the three destination centres after the pairing overlay is
dismissed; the taps reuse those coordinates, and only a tap that does not
land re-dumps.


== Plan

- Extend the hierarchy pass to return every match for the three labels in one
  dump and cache the centres in an associative array.
- Tap from the cache; verify the tapped destination's selected state with a
  cheap poll, and re-dump once when the check fails.
- Compare the run time and the PNGs against the current script.


== Acceptance

- The happy path performs one hierarchy dump per run, not one per tap.
- All three PNGs still show their destination, and a tap that misses falls
  back to a fresh dump instead of capturing the wrong screen.
- just check stays green.


== Non-goals

- none

== Files

- scripts/android-screens.sh


== Risks

- A cached coordinate is stale after rotation, cutout or locale changes; the
  AVD is a fixed pixel_6 profile in one locale, and the fallback covers it.


== Outcome

- Commit 2dc6fc0. One dump resolves all three destination centres and the
  selected node; the walk taps from the cache. A tap that does not land
  re-dumps, re-resolves the centre and retries before anything is captured.
  A traced warm run makes exactly one hierarchy dump.
