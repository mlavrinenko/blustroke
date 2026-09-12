#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Carry blustroke beyond English and one PC",
  priority: 8,
  tags: ("roadmap",),
  status: proposed(2026, 9, 13),
  links: related("ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ")[v1]
    + depends-on(
      "add-profiles-per-remote-machine.typ",
      "add-multilingual-stt-models.typ",
      "support-non-us-keyboard-layouts.typ",
      "add-a-two-pass-stt-mode.typ",
      "design-an-enclosure-for-the-dongle.typ",
      "move-the-development-guide-out-of-the-readme.typ",
    ),
)

== AS-IS

- v1 is one English model and one host layout. The dongle moves between
  machines, each of which may have a different keyboard layout and a different
  language need, and there is no way to express that.

== TO-BE

- A profile per remote machine carries the host layout and the STT language or
  model. Non-English and multilingual models are downloadable, and accuracy can
  be raised with a second pass. The hardware gets a case.

== Plan

+ Land the six children, one WIP at a time, in priority order.
+ Keep ROADMAP.md the durable map and let this umbrella order the work.

== Acceptance

+ `mt graph` shows the children under this umbrella.
+ Each child is closed or carries a recorded reason it was dropped.

== Non-goals

- Repeating v1 work or reproducing ROADMAP prose.

== Files

- tasks/
- ROADMAP.md

== Risks

- Language and layout are independent axes; conflating them in one setting
  will confuse users. Profiles keep them separate per machine.
