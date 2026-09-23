#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Retire the standalone bisect images",
  priority: 5,
  tags: ("firmware",),
  status: done(2026, 9, 23)[landed in 7c305c4],
)

== AS-IS

`firmware/src/bin/ble_only.rs` and `firmware/src/bin/led_stage.rs` are
standalone diagnostic images over the shared `firmware/src/bisect.rs`,
selected by `Mode::Plain`/`Mode::Stage` and fed by
`bringup::mpsl_plain`. The real gate image now relocates VTOR
(`gate.rs:81`) and carries the same ladder behind `--features
stage-blink`, so the two images duplicate diagnostics the shipped image
already has — and `ble_only.rs` never got the VTOR fix, so it would hang
before advertising. `bisect::run`'s plain path and `bringup::mpsl_plain`
exist only to serve them.


== TO-BE

One firmware image, `firmware/src/main.rs` -> `gate::run`, with the
`stage-blink` feature as the only diagnostic ladder. `bisect.rs` and
`bin/` are gone, `lib.rs` and `bringup.rs` describe the gate alone, and
`bringup::mpsl_plain` is deleted as dead code. No behaviour of the gate
image changes.


== Plan

+ Delete `firmware/src/bin/ble_only.rs`, `firmware/src/bin/led_stage.rs`
  and `firmware/src/bisect.rs`; drop `pub mod bisect;` from `lib.rs`.
  Check: `just fw build` links.
+ Remove `bringup::mpsl_plain` (its only caller was `bisect`) and rewrite
  the `lib.rs`/`bringup.rs` module docs that name the bisect images.
  Check: `just fw clippy` is clean.
+ Run `just outdatty-update` and commit the refreshed lock.
  Check: `just outdatty` reports no drift.
+ Run the gate: `just fw build`, `just fw fmt`, `just fw clippy`,
  `just check-dry`, `just check-file-size`, `just fix-check`.


== Acceptance

+ `firmware/src/bin/` and `firmware/src/bisect.rs` no longer exist; `rg
  bisect firmware/` finds nothing.
+ `just fw build` links exactly one image (`firmware`), with no unused
  `mpsl_plain` warning.
+ `just fix-check` is green.
+ `outdatty.lock` carries no entry for `bisect.rs`, `ble_only.rs` or
  `led_stage.rs`.


== Invariants

- The gate boot order stays: VTOR relocation, `embassy_nrf::init`,
  `with_timeslots` MPSL, SDC, the trouble stack, USB.
- The `stage-blink` ladder and its stage numbering stay as documented in
  `docs/firmware.md`.
- The firmware still builds `no_std` for `thumbv7em-none-eabi` through
  `just fw build`.


== Non-goals

- Changing what the gate image does or its `stage-blink` ladder.
- Adding a replacement diagnostic image or a host-side firmware test.
- Folding `bringup` into `gate`.


== Files

- firmware/src/bin/ble_only.rs
- firmware/src/bin/led_stage.rs
- firmware/src/bisect.rs
- firmware/src/lib.rs
- firmware/src/bringup.rs
- outdatty.lock


== Risks

- `led_stage`'s stage 0/0b checks (busy-loop run before interrupts, RTC1
  arrival) have no counterpart in `stage-blink`; a hang before
  `embassy_nrf::init` now shows only as "no green 1". Accepted, since
  `gate.rs` relocates VTOR before that call.
- Acceptance leans on `just fw build`, the only proof this `no_std`
  workspace links; there is no test arm.

