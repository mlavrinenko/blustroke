#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Gate the firmware tree in the duplication check",
  priority: 5,
  tags: ("firmware", "tooling"),
  status: done(2026, 9, 23)[landed in 0b53cee],
)

== AS-IS

`just check-dry` has two arms and neither scans `firmware/`.
`check-dry-firmware` is named for the dongle but runs over the root Rust
workspace (`src tests proto/src`); the Kotlin arm runs over the app. The
firmware tree carries 12 clones at the same 60-token bar: the gate image
(`main.rs`) and the two diagnostic bisect images (`bin/ble_only.rs`,
`bin/led_stage.rs`) each carry their own copy of the MPSL/SDC/trouble
bring-up, the advertise/GATT loop and the panic/HardFault handlers.

== TO-BE

A `check-dry-rust` arm scans every Rust tree in the repo — `src tests
proto/src firmware/src` — at the same 60-token bar as Kotlin, and reports 0
clones. The firmware's shared half lives once, in a library target: the
radio bring-up, the fault handlers and the diagnostic body; the three
images are thin entry points that differ only in what they actually do.

== Plan

+ Measure `firmware/src` at 60 and list the clones. Done: 12.
+ Add the `firmware` library target: move `ble`, `led` and `store` into it
  and add `bringup` (interrupts, MPSL, SDC, trouble stack, panic, HardFault)
  and `bisect` (the diagnostic images' shared body).
+ Rename `check-dry-firmware` to `check-dry-rust` and add `firmware/src` to
  its roots; update the recipe comments, `.mmz/config.yaml` (the `firmware`
  input on the `just check-dry` rule) and CONTRIBUTING.md; run `just
  outdatty-update`.
+ Prove it: `just check-dry` green, red on an injected copy in each tree,
  then `just fw build`, `just android fmt`, `just android lint`, `just
  android test` and `just fix-check`.

== Acceptance

+ `just check-dry` passes with the Rust arm at `-k 60` over `src tests
  proto/src firmware/src` and reports 0 clones.
+ Injecting a duplicated block into `firmware/src` makes the Rust arm fail;
  injecting one into the app still makes the Kotlin arm fail.
+ `just fw build` links all three images; each image keeps its name, its
  flash target and its behaviour.
+ The recipe comment, `.mmz/config.yaml` and CONTRIBUTING.md describe the
  renamed arm and the firmware root.

== Non-goals

- Lowering below 60 or excluding a firmware path from the scan.
- Deleting the bisect images or changing what each image does.
- A firmware test arm: the crate is `no_std` for a bare-metal target with
  no host-runnable tests.

== Files

- Justfile
- .mmz/config.yaml
- CONTRIBUTING.md
- firmware/src/

== Risks

- `firmware/` is a separate `no_std` workspace; the only proof the refactor
  links is `just fw build`, and there is no test arm to lean on.
- Moving `#[panic_handler]` and `HardFault` into the library must leave
  exactly one definition per image.
- CONTRIBUTING.md sits exactly at its 200-line linecop limit; any added
  line must be offset.
