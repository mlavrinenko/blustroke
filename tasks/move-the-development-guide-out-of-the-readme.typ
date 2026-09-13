#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Move the development guide out of the README",
  priority: 5,
  tags: ("tooling", "docs"),
  status: done(2026, 9, 13),
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1],
)

== AS-IS

- README.md (107 lines) mixes the product with development material: the
  Development section, the asset recipes in Quick start, and the host CLI.
  CONTRIBUTING.md is at 191 lines, close to its 200-line cap.

== TO-BE

- README.md is product-facing: what it is, how to build and install it, how to
  use it, privacy, links, licence.
- Development material lives in a `docs/` page (the natural home; CONTRIBUTING
  is full and is about conventions, not a guide), linked from README and
  CONTRIBUTING.

== Plan

+ Create `docs/development.md` and move the Development section and the
  dev-only recipes there.
+ Trim the README quick start to the user path: build the firmware, flash it,
  install the app, pair, dictate, download a model.
+ Keep the host CLI documented, either as a user tool in the README or in the
+ dev page with the rest; decide once and link.
+ Update `.linecop.yaml`, `outdatty.yaml`, and every link, then run
+ `just outdatty-update` and `just check`.

== Acceptance

+ README.md contains no development-only material and no stale recipe list.
+ `docs/development.md` covers building, testing, flashing and the asset
+ recipes, and is linked from README and CONTRIBUTING.
+ `just check` is green and no link is broken.


== Outcome

- README (107 -> 80 lines) is product-facing: the quick start is the user path
  (build the firmware, flash it, install the app, pair, dictate, download a
  model in **Models**), and the old Development section and the asset recipe
  list are gone. `docs/development.md` (71 lines) carries the dev shell, the
  build/test/gate recipes, the Android asset recipes and the host CLI, and
  links `docs/firmware.md` and `android/README.md` for their detail.
- The host CLI moved to the dev page: it exists to exercise the protocol
  without a phone, so it is not part of the phone-to-dongle user path; the
  README Components table still names `src/`.
- The page is linked from the README Documentation list and from a line under
  CONTRIBUTING's title.
- `.linecop.yaml` unchanged: `docs/development.md` is 71 lines and CONTRIBUTING
  194, both under the 200 cap, so no override was needed.
- `outdatty.yaml`: `docs/development.md` added as a dependent of `cli-docs` and
  `dev-docs`; `just outdatty-update` recorded the lock, which also moved
  `firmware-build`'s CONTRIBUTING hash.
- `just check` green: linecop clean, outdatty reports all 7 groups current,
  every other arm skipped as fresh. Commit 7e11024.


== Non-goals

- Rewriting CONTRIBUTING's conventions.
- A docs site generator.

== Files

- README.md
- CONTRIBUTING.md
- docs/development.md
- .linecop.yaml
- outdatty.yaml

== Risks

- outdatty and linecop act on new paths; a missing entry is a stale gate, not
  just a doc bug.
