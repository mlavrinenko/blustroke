#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Type corrected text over USB HID",
  priority: 8,
  tags: ("firmware", "hid", "cli"),
  status: done(
    2026,
    9,
    12,
  )[corrections and cut verified on hardware; ReleaseAll arm reviewed; long-frame chunking filed],
  links: depends-on(
    "serve-proto-frames-over-a-bonded-gatt-link.typ",
    "derive-minimal-corrections-from-text-snapshots.typ",
  )
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 3],
)

== AS-IS

The gate already keeps a bounded shadow, applies `proto::plan` to each `Text`
frame, writes 8-byte boot reports with a press/pause/release per stroke, and
accepts the Boot protocol. What is missing: `Frame::ReleaseAll` is a no-op
(`firmware/src/ble.rs`), a disconnect never forces an all-zero report, and the
CLI sends one snapshot per session, so the backspace/retype path has never run
on hardware.

== TO-BE

`ReleaseAll` and a disconnect both make the keyboard task emit a release-all
report, so the host never sees a stuck key. The CLI can send a snapshot
sequence in one session, and a desk test shows append, replace and delete
sequences landing as the last snapshot.

== Plan

+ Carry a release-all command to the keyboard task: either a small queue enum
  or a signal the task `select`s on, so a disconnect can force `[0; 8]`.
+ Send a release-all on `Frame::ReleaseAll` and when a connection drops.
+ CLI: accept several texts sent in order after one `Reset` (multiple
  positionals or a `revise` recipe), `--dry-run` printing every frame.
+ Desk test: `hello wrold`, then `hello world`, then `hel`; read the host text;
  unplug and replug to confirm no stuck key.

== Acceptance

+ The corrected text on the host matches the last snapshot for append,
  replace and delete sequences.
+ ReleaseAll and a disconnect leave no key held.
+ `just check` is green, firmware arms included.

== Non-goals

- Non-US layouts; the layout trait exists for them.
- Flow control back to the phone.

== Files

- firmware/src/ble.rs
- firmware/src/main.rs
- src/lib.rs
- src/main.rs
- tests/cli.rs
- Justfile

== Risks

- HID timing: too fast a press/release pair drops characters on some hosts;
  tune the inter-stroke delay from the desk test.
- The host's active layout decides the characters; a non-US host mistypes
  even correct scancodes.
- `drain` awaits the stroke queue inside the GATT event handler, so a very
  long snapshot can delay the ATT response; fine for the desk strings, and
  flow control is a later phone-side concern.


== Outcome

- Verified on hardware 2026-09-12 on the release image: `just revise
  "hello wrold" "hello world" "hel"` left `hel` in the editor, so append,
  replace and delete all plan and type correctly.
- `just cut "<long sentence>"` typed the full text, cut the BLE link
  mid-typing, and left no key held; the next real keystrokes were normal. The
  cut can occasionally miss the connection on the first try.
- The disconnect release-all is exercised; `Frame::ReleaseAll` has no sender
  yet (the phone will emit it), so that arm is code-reviewed only.
- A ~780-byte snapshot failed with `BLE error: Operation is not supported`
  before typing: the frame exceeds the ATT write limit. Filed as
  `chunk-long-proto-frames-across-att-writes.typ`.
- `just check` green.

