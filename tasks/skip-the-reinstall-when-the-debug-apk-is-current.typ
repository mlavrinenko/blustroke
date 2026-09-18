#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Skip the reinstall when the debug APK is current",
  priority: 4,
  tags: ("android", "tooling"),
  status: done(2026, 9, 18)[landed in 2dc6fc0],
  links: related(
    "add-a-headless-emulator-screenshot-loop.typ",
  )[same screenshot loop],
)

== AS-IS

Every run of `just android-screens` streams the debug APK to the emulator
(`adb install -r`, ~3.6s) even when the APK on disk is the one already
installed, so a re-run after no source change pays for nothing.


== TO-BE

The script installs only when the APK is newer than the installed package,
using the `pm path` + `stat -c %Y` probe `android-device-fixtures` already
uses; a rebuilt APK still installs before the screenshots.


== Plan

- After boot, read the installed path with `pm path` and compare its mtime to
  the local APK's.
- Skip `adb install` when the installed copy is at least as new; keep the
  `pm clear` so every run still starts from fresh app data.
- Time a warm run, then touch a Kotlin source and re-run to see the install.


== Acceptance

- A warm re-run logs no "Performing Streamed Install" and still writes the
  three PNGs.
- A rebuilt APK is installed before the walk.
- just check stays green.


== Non-goals

- none

== Files

- scripts/android-screens.sh


== Risks

- mtime comparison across host and guest clocks can mislead; the emulator
  syncs its clock from the host, and the same probe already gates
  android-device-fixtures.


== Outcome

- Commit 2dc6fc0. The script gates `adb install` on `pm path` + `stat -c %Y`
  against the local APK, so a warm re-run logs no "Performing Streamed
  Install" and still writes the three PNGs. A rebuilt APK installs once and
  the boot snapshot is re-saved, so the run after it skips again.
