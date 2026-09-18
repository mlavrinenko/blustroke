#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Carry blustroke beyond English and one PC",
  priority: 8,
  tags: ("roadmap",),
  status: proposed(2026, 9, 13),
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[v1]
    + depends-on(
      "add-profiles-per-remote-machine.typ",
      "add-multilingual-stt-models.typ",
      "add-a-pinned-vm-for-host-layout-tests.typ",
      "generate-keyboard-layout-data-from-xkb.typ",
      "let-users-define-their-own-keyboard-layouts.typ",
      "switch-host-layouts-between-words.typ",
      "add-a-two-pass-stt-mode.typ",
    ),
)

== AS-IS

- v1 is one English model and one host layout. The dongle moves between
  machines, each of which may have a different keyboard layout and a different
  language need, and there is no way to express that.

== TO-BE

- A device per remote machine carries the host layouts, and the global model
  choice is bound to that device at activation. Non-English and multilingual models are downloadable, accuracy can be
  raised with a second pass, and a host layout is generated data a device
  picks, so adding a language or a layout is configuration plus `just layouts`
  rather than new code.

== Plan

+ Land the children, one WIP at a time, in priority order.
+ Keep ROADMAP.md the durable map and let this umbrella order the work.

== Acceptance

+ Every major language can be dictated: a device's layout-derived languages resolve
  to a model, and adding a language or a host layout is configuration plus
  `just layouts`, with no new table written by hand.
+ The pinned host VM verifies each generated layout end to end.
+ Each child is closed or carries a recorded reason it was dropped.
+ `mt graph` shows the children under this umbrella.

== Non-goals

- Repeating v1 work or reproducing ROADMAP prose.

== Files

- tasks/
- ROADMAP.md

== Risks

- Language and layout are independent axes; conflating them in one setting
  will confuse users. Devices keep them separate per machine.
