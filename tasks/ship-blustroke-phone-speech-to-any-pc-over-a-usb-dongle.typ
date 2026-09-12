#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "ship blustroke: phone speech to any PC over a USB dongle",
  priority: 9,
  tags: ("roadmap",),
  status: proposed(2026, 9, 11),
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


== Non-goals

- Reproducing ROADMAP.md prose in tasks.
- Filing speculative work beyond the next phase.


== Files

- ROADMAP.md
- tasks/


== Risks

- Task-per-phase can drift from ROADMAP.md; the done-gate on each phase
  task must cite the roadmap section it closes.

