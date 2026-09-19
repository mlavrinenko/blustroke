#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Name domain recipes only under their module",
  priority: 4,
  tags: ("dev",),
  status: done(2026, 9, 20),
)

== AS-IS

The facade keeps an alias for every moved recipe, so `just dongle-scan`
wraps `just dongle scan`, `just android-build` wraps `just android build`,
`just firmware-release` wraps `just fw release`, and so on — about forty
one-line wrappers whose only job is to duplicate a name that already has a
home. `just dongle scan` works today as well, so two names exist for one
recipe.


== TO-BE

The root Justfile holds the project-wide verbs only (`check`, `test`,
`fmt`, `cover`, `release`, `fetch`, ...) and the `mod` lines; the domain
recipes are reached only as subcommands — `just android build`,
`just android test`, `just android models`, `just dongle scan`,
`just dongle bond`, `just fw release`, `just fw flash`, `just device
click`. The `checks` and `dev` modules fold back into the root, since their
recipes were project-wide verbs, not a domain. `.just/` keeps `android`
(which absorbs `models`), `device`, `dongle` and `fw`.


== Plan

+ File this task and finish the device-verbs task first, so the new verbs
  already live at their final names.
+ Move the generic recipes from `.just/checks.just` and `.just/dev.just`
  into the root Justfile, delete those modules, and delete `.just/models.just`
  after folding its recipes and variables into `.just/android.just`.
+ Delete every domain alias from the root and rename the module recipes to
  the bare verb (`android-build` becomes `android build` in the module).
+ Update `.mmz/config.yaml` rule names to the new argv
  (`just android lint`, `just android compile`, `just fw fmt/clippy/machete`)
  and the arms of `check`; keep `match: exact` where it was.
+ Update every reference: CI workflows, flake.nix comments, AGENTS.md,
  CONTRIBUTING.md, ROADMAP.md, README.md, android/README.md and docs/.
+ Refresh outdatty.lock, run `just check`, and drive the phone once through
  the new names.


== Acceptance

- `just --list` has no `android-`, `dongle-` or `firmware-` alias; those
  recipes answer only as module subcommands.
- `just check`, `just fix-check`, `just android test`, `just android lint`,
  `just fw release` and `just device ui` all run.
- The mmz rule names match the new argv, and `just check` is green.
- No doc, workflow or comment names a deleted alias.


== Non-goals

- No renaming of the project-wide verbs; `just check`, `just test`,
  `just cover` and their mmz identities stay.


== Files

- Justfile
- .just/android.just
- .just/device.just
- .just/dongle.just
- .just/firmware.just
- .mmz/config.yaml
- .github/workflows/ci.yml
- .github/workflows/release.yml
- flake.nix
- AGENTS.md
- CONTRIBUTING.md
- README.md
- ROADMAP.md
- android/README.md
- docs/


== Risks

- A green-suite shortcut: grepping docs for `just android-` misses prose
  like "just android" in a sentence; review each hit.
- The mmz rule names and the `(mmz "...")` arms must change together, or
  every arm turns into an unmatched-command error.

