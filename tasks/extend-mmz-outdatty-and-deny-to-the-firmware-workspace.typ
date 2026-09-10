#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Extend mmz, outdatty and deny to the firmware workspace",
  priority: 7,
  tags: ("tooling", "gates"),
  status: proposed(2026, 9, 11),
  links: depends-on(
    "stand-up-the-firmware-workspace-for-thumbv7em-none-eabi.typ",
  )
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 0 step],
)

== AS-IS

Every gate is scoped to the root std crate; a firmware crate would build
and lint outside them.


== TO-BE

`firmware/` is covered by the same gates: mmz arms with declared inputs,
outdatty couples its sources, and `deny` allows the two non-MIT licenses
deliberately.


== Plan

+ Add mmz rules and scopes for the firmware crate.
+ Add an outdatty group for firmware sources and their dependents.
+ Add `LicenseRef-Nordic-5-Clause` and `BSD-3-Clause` to `deny.toml`,
  each with a comment saying why.


== Acceptance

+ `just check` runs the firmware arms; `just deny` passes.
+ `just outdatty-check` is clean.


== Non-goals

- Coverage and CRAP for `no_std` firmware; they stay host-only.


== Files

- .mmz/config.yaml
- outdatty.yaml
- deny.toml


== Risks

- An unmatched mmz command is a hard error; every new arm needs its rule.

