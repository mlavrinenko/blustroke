#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add wait, long-press and fill verbs to the device module",
  priority: 5,
  tags: ("dev",),
  status: done(2026, 9, 20),
)

== AS-IS

`just device` can tap a labelled node and hold raw coordinates, but a screen
that is still animating needs a retry loop by hand, holding a labelled node
means reading `ui` and pasting its point, and typing into a field means
tapping it first and then running `device text` separately.


== TO-BE

`just device wait-text NEEDLE [TIMEOUT]` polls the hierarchy until the node
appears and prints its tap point; `long-press-text NEEDLE [MS]` holds the
ranked match; `fill NEEDLE TEXT` taps the editable match and types TEXT.
All three live in `scripts/device-ui.py` next to `find`/`tap-text`.


== Plan

+ Add the three subcommands to `scripts/device-ui.py`, reusing the ranking
  and ancestor-anchored point logic.
+ Add the recipes to `.just/device.just`.
+ Name them in the device bullet in AGENTS.md and the device section of
  docs/development.md.
+ Verify on the Honor: wait until Models appears, long-press a model row,
  fill the device editor's name field; then `just check`.


== Acceptance

- `just device wait-text "SPEECH MODELS" 5` returns once the node appears and
  fails after the timeout when it never does.
- `long-press-text` and `fill` drive the real screen (a long hold on a model
  row, a typed name in the device editor).
- `just check` is green.


== Non-goals

- No scrolling, pinch or gesture verbs.


== Files

- scripts/device-ui.py
- .just/device.just
- AGENTS.md
- docs/development.md


== Risks

- `wait-text` dumps the hierarchy every poll, so a long timeout is slow on a
  busy screen; half-second polls keep it usable.

