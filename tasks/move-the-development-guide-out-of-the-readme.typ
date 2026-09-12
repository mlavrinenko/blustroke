#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Move the development guide out of the README",
  priority: 5,
  tags: ("tooling", "docs"),
  status: proposed(2026, 9, 13),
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
