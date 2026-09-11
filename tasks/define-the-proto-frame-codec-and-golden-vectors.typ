#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Define the proto frame codec and golden vectors",
  priority: 9,
  tags: ("proto", "protocol"),
  status: proposed(2026, 9, 11),
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 2],
)

== AS-IS

No `proto/` crate exists. The phone, the host CLI and the dongle have no
shared wire contract; the only description of the bytes is prose in
ROADMAP.md, so each side would invent its own framing and drift.


== TO-BE

`proto/` is a workspace member that builds for the host and for
`thumbv7em-none-eabi`. It owns the frame codec and pins the byte format with
golden vectors, so every frame the Kotlin app, host CLI or firmware handles
is defined (and rejected) in exactly one place. It also owns the GATT
service/characteristic UUID constants, again as the single source.


== Plan

+ Create `proto/` as a workspace member, `#![no_std]` with an optional
  `std` feature used only by host-side errors and tests.
+ Define the frame as a u16-LE length, a one-byte opcode, then a payload:
  Text snapshot (UTF-8), ReleaseAll, Ping. Length framing lets one logical
  frame span several ATT writes, bounded by a documented maximum.
+ Define the service/characteristic UUIDs as constants.
+ Add golden vectors: hand-written bytes for each opcode, round-trip,
  truncation, unknown opcode, and an oversized-length rejection.
+ Add a `proto` input scope to `.mmz/config.yaml` and the crate to
  `outdatty.yaml`'s `require_tracked` with a docs group.
+ Run `cargo test -p proto`, `cargo build -p proto --target
  thumbv7em-none-eabi`, `just fix-check`.


== Acceptance

+ `cargo test -p proto` is green, including decoding a frozen byte vector
  and rejecting a truncated frame and an unknown opcode.
+ `cargo build -p proto --target thumbv7em-none-eabi` is green.
+ `just fix-check` is green and mmz knows the new crate.


== Non-goals

- Stroke mapping and the diff engine; those are separate tasks.
- The Kotlin port; phase 5 repeats the golden vectors in Kotlin.


== Files

- proto/Cargo.toml
- proto/src/lib.rs
- proto/src/frame.rs
- Cargo.toml
- .mmz/config.yaml
- outdatty.yaml


== Risks

- Locking the format before the app exists: keep it small and versioned by
  opcode, and treat the golden vectors as the compatibility test.
- A frame larger than the dongle's bounded buffer must be rejected, not
  truncated silently; the parser owns that check.

