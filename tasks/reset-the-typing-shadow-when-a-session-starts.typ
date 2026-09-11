#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Reset the typing shadow when a session starts",
  priority: 7,
  tags: ("proto", "firmware", "cli"),
  status: wip(
    2026,
    9,
    12,
  )[0x04 Reset clears the shadow; CLI sends it before Text],
)

== AS-IS

The firmware treats every `Text` frame as a full snapshot and types only the
difference against its shadow. The same snapshot twice is a no-op, so a
repeated `just type "…"` does nothing, and nothing can tell the dongle that a
new session starts fresh.


== TO-BE

`proto` carries a reset frame; the dongle clears its shadow and frame
accumulator on it. The desk CLI sends reset before `type` so every invocation
types the whole text, and the Android app sends it when the user starts a new
dictation.


== Plan

+ Add opcode `0x04 Reset` (no payload) to `proto::Frame` with encode/decode
  and a golden vector; keep `0x01`-`0x03` stable.
+ Firmware: on `Reset`, clear the frame accumulator and the shadow.
+ CLI: send `Reset` then `Text`; `--dry-run` prints both frames.
+ Tests: proto round-trip and golden vector, CLI dry-run assertion, desk run.


== Acceptance

+ `just type "hi"` twice types `hi` both times.
+ `just type "hi"` then `just type "hello there"` still corrects via
  backspaces and types the difference.
+ `just check` green.


== Non-goals

- Resetting the shadow on every connection; a transient reconnect must keep
  it so corrections still apply.
- Changing the existing opcodes.


== Files

- proto/src/frame.rs
- firmware/src/ble.rs
- src/lib.rs
- src/main.rs
- tests/cli.rs


== Risks

- A missed reset leaves the no-op behaviour; a spurious one retypes text. The
  app must send it exactly once per session, tied to a visible action such as
  the push-to-talk press, never to a reconnect.

