#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Boot the AVD from a snapshot after the first run",
  priority: 4,
  tags: ("android", "tooling"),
  status: done(2026, 9, 18)[landed in 2dc6fc0],
  links: related(
    "add-a-headless-emulator-screenshot-loop.typ",
  )[same screenshot loop],
)

== AS-IS

The AVD cold-boots on every run (`-no-snapshot`), 24s of the 51s warm run and
the single largest cost, though the app is reinstalled and `pm clear`ed
anyway.


== TO-BE

The first run boots cold and records a boot-complete snapshot; later runs load
it in a few seconds and still reinstall the APK and clear app data, so the
rendered state is unchanged. A changed emulator or system image invalidates
the snapshot and rebuilds it.


== Plan

- Split the boot path: cold with snapshot save on the first run, snapshot
  load afterwards.
- Stamp the snapshot with the emulator version (or the SDK store path) and
  rebuild when it differs or the load fails.
- Keep a forced-cold path for a full cold-boot check.


== Acceptance

- Runs after the first reach the booted state in seconds and produce the same
  three PNGs.
- A version change or a failed load falls back to a cold boot automatically.
- The forced-cold path still works and leaves no emulator behind.


== Non-goals

- none

== Files

- scripts/android-screens.sh


== Risks

- Snapshot resume is not an OS cold boot, so boot-time regressions stop being
  covered per run; the forced-cold path keeps that check available.


== Outcome

- Commit 2dc6fc0. The first run cold-boots and saves a `screens` snapshot
  stamped with the emulator version and system image; later runs load it and
  still reinstall the APK and `pm clear`. A stamp mismatch, a missing
  snapshot, or a load the emulator rejects rebuilds cold, and
  `BLUSTROKE_SCREENS_COLD=1` forces the cold path. The warm run drops to
  ~17s from 51s.
