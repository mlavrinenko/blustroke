#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Reset the typing shadow when a session starts",
  priority: 7,
  tags: ("proto", "firmware", "cli"),
  status: done(2026, 9, 12)[hi twice typed twice; append semantics confirmed],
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
+ The reset does not disturb the backspace/retype path: a snapshot revised
  within one session still corrects (exercised by the typer task's desk test).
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


== Outcome

- Verified on hardware 2026-09-12 on the release image: `just type "hi"` twice
  produced `hihi`, so `0x04` clears the shadow, and `just type "hello there"`
  then appended the whole string (`hihihello there`).
- That append is the intended CLI semantics: one invocation is one session, so
  it types its snapshot from scratch and the screen accumulates. Corrections
  happen only inside a session, when a later snapshot revises an earlier one;
  the CLI sends one snapshot per run, so the backspace path is the typer
  task's desk test.
- `--dry-run` for `hi`: `01 00 04` then `03 00 01 68 69`.
- `just check` green, firmware arms included.


