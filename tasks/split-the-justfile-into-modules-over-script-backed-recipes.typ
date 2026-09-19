#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Split the Justfile into modules over script-backed recipes",
  priority: 4,
  tags: ("dev",),
  status: done(2026, 9, 20),
)

== AS-IS

`Justfile` is 1054 lines and 83 recipes in one flat namespace: Rust gates,
Android build/fetch/push, firmware, dongle pairing, coverage, release and
adb poking all in one file, with 23 recipes carrying bodies longer than
five shell lines (android-device-fixtures alone is 127). Driving the phone
during a session is hand-rolled adb + uiautomator parsing every time.


== TO-BE

The root `Justfile` is a facade: settings, one `mod` per domain, and a
thin wrapper per public recipe so every documented name (`just check`,
`just android-install`, the mmz rule identities) still resolves. The
recipes and their prose live under `.just/` (`android`, `models`,
`checks`, `dev`, `firmware`, `dongle`, `device`), each module running from
the repo root. Every shell body over five lines moves to a `scripts/`
script. A new `device` module drives the attached phone — `just device
click X Y`, `long-press`, `swipe`, `text`, `key`, `screenshot`, `ui`,
`find`, `tap-text`, `start`, `stop`, `fixtures` — with the hierarchy
parsing in `scripts/device-ui.py` and no per-session scriptery.


== Plan

+ Add the module files under `.just/`, each with the preamble (`set
  shell`, `set quiet`, `set ignore-comments`, `set working-directory :=
  '..'`), and move each recipe and its comment block; module names drop
  the redundant prefix (`android-build` becomes `android build`).
+ Shrink the root to `mod` statements plus wrappers
  (`android-build: (android::build)`), keeping arity, defaults and
  variadics intact, and keep `default`.
+ Extract every long body to `scripts/` — fetch, pair, cut, sherpa,
  hotwords, models and push, device fixtures, dongle verbs,
  cover/crap/lcov, references, release, mutants-diff, alert — and leave
  one-line recipes.
+ Add the device module: adb verbs plus `scripts/device-ui.py`
  (dump/find/tap-text) and the fixture script; keep
  `android-device-fixtures` as a wrapper over `device::fixtures`.
+ Update the coupling: `gates-meta` inputs and comment in
  `.mmz/config.yaml`, the `dev-docs` group and `require_tracked` in
  `outdatty.yaml`, and the Justfile prose in AGENTS.md, CONTRIBUTING.md
  and docs/development.md.


== Acceptance

- The set of names from `just --list` before and after is identical; no
  recipe outside `scripts/` has a shell body longer than five lines.
- `just check`, `just fix-check`, `just android-test` and
  `just firmware-release` all run from the facade; `just android build`
  and `just device screenshot` work as module subcommands.
- `just device tap-text Models` lands on the Models screen on the Honor,
  and `just device long-press X Y` raises the same state a manual press
  did.
- `just check` re-runs a moved gate when its script changes (mmz sees it).


== Non-goals

- No public recipe renaming; `just check`, `just android-...` and the mmz
  rule names stay as they are.
- No change to what any recipe does.


== Files

- Justfile
- .just/ (one .just per domain)
- scripts/ (the extracted bodies, plus device-ui.py)
- .mmz/config.yaml
- outdatty.yaml
- AGENTS.md
- CONTRIBUTING.md
- docs/development.md


== Risks

- A module recipe runs in the module's directory unless
  `set working-directory := '..'`, which would silently break every
  relative path; every module carries the setting.
- Wrapper forwarding must keep variadics and defaults exact
  (`just test <filter>`, `just cut a b`, `just flash ELF=...`).
- Renaming mmz rule identities would strand the gate cache; the wrapper
  names keep them.

