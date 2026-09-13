#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "ship blustroke: phone speech to any PC over a USB dongle",
  priority: 9,
  tags: ("roadmap",),
  status: done(2026, 9, 13)[v1 shipped and verified end to end],
  links: depends-on(
    "stand-up-the-firmware-workspace-for-thumbv7em-none-eabi.typ",
    "build-nrfdfu-from-source-and-add-a-just-flash-recipe.typ",
    "extend-mmz-outdatty-and-deny-to-the-firmware-workspace.typ",
    "prove-mpsl-ble-and-usb-hid-coexist-at-0x1000.typ",
  )
    + depends-on("build-the-host-cli-to-stream-text-over-ble.typ")
    + depends-on(
      "type-corrected-text-over-usb-hid.typ",
      "persist-and-clear-bonds-across-reboots.typ",
      "measure-offline-stt-on-the-honor.typ",
      "port-the-proto-frame-codec-to-kotlin.typ",
      "connect-the-app-to-the-dongle-over-ble.typ",
      "dictate-through-a-foreground-service-with-a-toggle.typ",
      "finish-the-dictation-screen-and-pairing-help.typ",
    ),
)

== AS-IS

ROADMAP.md holds the phases, pins and risks, but nothing is filed as tasks:
the next step lives in prose and in the agent's head, and dependencies
between phases are only implied by order.


== TO-BE

One umbrella task whose children are the phase tasks, wired with
`depends-on`, so `mt ls @next`, `mt graph` and priority order the work.
ROADMAP.md stays the durable map; the tasks are the push list.


== Plan

+ File phase 0 and phase 1 now, then each next task as its predecessor
  closes (one task per turn).
+ Link each child `related` to this umbrella and `depends-on` to its
  predecessor.
+ File a mindtape task for any gap this exposes (parent/child view,
  roadmap rendering); do not implement it here.


== Acceptance

+ `mt graph` shows the phases in dependency order.
+ The next startable task is reachable from `mt ls @next` with no
  hand-maintained ordering.
+ Every phase in ROADMAP.md has a task or a recorded reason it is deferred.


== Outcome

- v1 is shipped and hardware-verified end to end: phone speech → BLE → dongle
  → USB HID on the host, with corrected text, key chords, configurable
  commands, a model catalog, pairing and bond persistence.
- The tracker ran 43 tasks across phases 0-5 and the follow-ups filed along
  the way: the privacy and secrets gates, the protocol version handshake, the
  model catalog and picker, the redesign, Clear, custom keys and commands, and
  the firmware boot indication.
- ROADMAP.md holds the durable map, the pins and the standing risks. Deferred:
  Windows and macOS layouts, a 2-pass STT rewrite, the Moonshine engine
  (cancelled as ~5x slower), and a printed enclosure (cancelled: bought off
  the shelf).


== Non-goals

- Reproducing ROADMAP.md prose in tasks.
- Filing speculative work beyond the next phase.


== Files

- ROADMAP.md
- tasks/


== Risks

- Task-per-phase can drift from ROADMAP.md; the done-gate on each phase
  task must cite the roadmap section it closes.

