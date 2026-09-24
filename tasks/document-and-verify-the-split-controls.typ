#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Document and verify the split controls",
  priority: 6,
  tags: ("android", "tooling"),
  status: done(
    2026,
    9,
    24,
  )[docs in ce71149; four-combination Honor pass and umbrella close pending the device],
  links: depends-on(
    "hold-one-dongle-link-outside-the-dictation-session.typ",
    "pause-and-resume-dictation-inside-one-session.typ",
    "split-the-dictate-controls-into-a-dongle-pill-and-a-listen-control.typ",
    "give-the-dictate-screen-an-explicit-session-line.typ",
    "record-sent-keystrokes-in-the-session-timeline.typ",
    "draw-sends-into-the-transcript-timeline.typ",
    "fire-commands-without-a-link-and-record-the-drop.typ",
  ),
)

== AS-IS

- `android/README.md` describes Listen as start and stop over a merged link
  and mic, the chip's noun list and New in the overflow;
  `docs/android-sessions.md` describes meta version 1 without sends.


== TO-BE

- Both docs describe the two controls, pause, the session line, the send
  events and meta version 2; the four combinations are verified on the Honor
  and the umbrella is closed.


== Plan

+ Update `android/README.md` and `docs/android-sessions.md`; touch
  `ROADMAP.md` only if a standing risk or pin moved.
+ Run `just outdatty-update` if a coupled group changed and commit the lock
  with the docs.
+ Full gates with the fix pass first: `just fix-check`, `just android check`,
  `just check`.
+ Device pass over the four combinations and the transcript badges, then
  close the umbrella with an Outcome.


== Acceptance

+ The docs match the shipped behavior and cite the right files.
+ The four combinations are checked on the device.
+ All gates are green and the umbrella's children are closed.


== Non-goals

- New feature work; this child only documents and verifies.


== Files

- android/README.md
- docs/android-sessions.md
- ROADMAP.md
- outdatty.yaml
- outdatty.lock


== Risks

- none

