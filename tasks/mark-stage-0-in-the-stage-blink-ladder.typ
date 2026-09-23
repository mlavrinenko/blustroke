#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Mark stage 0 in the stage-blink ladder",
  priority: 5,
  tags: ("firmware",),
  status: done(2026, 9, 23)[landed in cbe7202],
)

== AS-IS

The `stage-blink` ladder starts at green 1, the first mark after
`embassy_nrf::init` and the LED setup. Nothing marks the step the retired
`led_stage` image covered with a busy loop: the CPU and the LED work
before any timer wait, so a dead RTC1/time driver is distinguishable from
a dead boot. A hang in the first `Timer::after` now reads only as "green 1
never comes".


== TO-BE

A fast green double-pulse, busy-waited with no timer and no interrupt,
fires as stage 0 immediately before green 1 in `stage-blink` builds. Its
shape is fast where the numbered marks are slow, so it cannot be miscounted
as green 1 or green 2. The green 1-5 and red 1-2 marks and their timing are
unchanged, and the production image is untouched: the mark and its constants
are behind the feature, so production boot time does not change.


== Plan

+ Add the stage-0 timing constants and a `stage_zero` busy-wait mark in
  `firmware/src/led.rs`. Check: `just fw clippy` is clean.
+ Call it in `gate.rs` right before `stage_green(green, 1)`.
  Check: `just fw release --features stage-blink` builds.
+ Document it in the `led.rs` module doc, the feature comment in
  `firmware/Cargo.toml` and the ladder paragraph in `docs/firmware.md`.
  Check: docs name stage 0.
+ Run `just fw build` (no feature), `just check` and `just fix-check`.


== Acceptance

+ `just fw release --features stage-blink` links; `just fw build` links
  with the mark compiled out.
+ The ladder paragraph in `docs/firmware.md` and the `stage-blink` comment
  in `firmware/Cargo.toml` list a fast green 0 before green 1.
+ `just check` and `just fix-check` are green.
+ The mark costs at most ~200 ms, and only in `stage-blink` builds.


== Non-goals

- A mark before `embassy_nrf::init` (raw GPIO): the retired image did not
  have one either, and it would need `unsafe` pin pokes.
- Changing the production boot blip or the seed-wait warning.


== Files

- firmware/src/led.rs
- firmware/src/gate.rs
- firmware/Cargo.toml
- docs/firmware.md


== Risks

- The busy-wait assumes the 64 MHz core the retired image's `asm::delay`
  assumed; a wrong clock only stretches or shrinks a diagnostic blink.
- The mark adds ~200 ms to a ladder that already costs ~11 s, so the
  diagnostic boot grows by under 2%.

