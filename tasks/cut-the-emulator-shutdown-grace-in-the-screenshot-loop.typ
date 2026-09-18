#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Cut the emulator shutdown grace in the screenshot loop",
  priority: 3,
  tags: ("android", "tooling"),
  status: done(2026, 9, 18)[landed in 2dc6fc0],
  links: related(
    "add-a-headless-emulator-screenshot-loop.typ",
  )[same screenshot loop],
)

== AS-IS

Cleanup runs `adb emu kill` and then polls the process for up to 10s (20 x
0.5s) before SIGTERM, adding dead time to the end of every run.


== TO-BE

The emulator gets a ~2s grace, then a terminate/kill, and the script exits
only after `adb devices` no longer lists emulator-5554.


== Plan

- Shorten the grace loop and escalate SIGTERM to SIGKILL if the pid survives.
- Assert `emulator-5554` is absent before the trap returns.


== Acceptance

- `just android-screens` exits with no emulator in `adb devices`.
- The shutdown phase drops from up to 10s to a couple of seconds.
- just check stays green.


== Non-goals

- none

== Files

- scripts/android-screens.sh


== Risks

- A hard kill can leave the AVD disk dirty, but `-no-snapshot` means there is
  no snapshot to lose and var/android is disposable.


== Outcome

- Commit 2dc6fc0. `adb emu kill` gets a 2s grace before SIGTERM/SIGKILL, and
  the trap returns only after `emulator-5554` leaves `adb devices`; a run
  exits with no emulator behind it.
