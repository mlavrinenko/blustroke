#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Relieve the line-cap pressure on docs and firmware",
  priority: 3,
  tags: ("tooling", "docs", "firmware"),
  status: wip(2026, 9, 12)[measuring and relieving the line caps],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[repo hygiene],
)

== AS-IS

- `android/README.md` sits at 199 lines against linecop's 200-line Markdown cap
  and `firmware/src/ble.rs` at exactly 500 against the Rust cap. Every further
  edit forces either shaving unrelated wording or an improvised split, and the
  shaving hides the real change in the diff.
- The caps live in the flake's linecop configuration, so the pressure returns
  with each feature rather than being a one-off.

== TO-BE

- A deliberate policy that scales: either the caps are raised with a recorded
  reason, or the files are split along real seams (the docs by topic; `ble.rs`
  by concern such as the GATT table, connection state and the frame drain), so
  a feature edit no longer fights the limit.

== Plan

+ Measure how much headroom each capped file actually needs, and how close the
  others sit.
+ Prefer splitting over raising for `firmware/src/ble.rs`, which is a
  hardware-verified module: keep the reviewable pieces contiguous and re-run
  the firmware gates after the move.
+ For the docs, split `android/README.md` into focused pages under `docs/` (or
  raise the Markdown cap if the current file is one coherent page).
+ Record the decision where the cap is enforced (the flake or `CONTRIBUTING.md`,
  which is itself near its own cap) and, if the cap changes, say why.

== Acceptance

+ The next additive change to either file needs no shaving.
+ `just check`, `just firmware` and `just android-build` are green after the move.
+ The chosen policy is written down next to the limit it describes.

== Non-goals

- Removing the caps outright; unbounded files lose the signal they provide.
- Reformatting unrelated code while splitting.

== Files

- flake.nix
- firmware/src/ble.rs
- android/README.md
- AGENTS.md

== Risks

- Raising caps wholesale weakens the signal for every file.
- Splitting a hardware-verified firmware module risks a subtle move error; the
  firmware gates catch compile errors but not a changed register write.
