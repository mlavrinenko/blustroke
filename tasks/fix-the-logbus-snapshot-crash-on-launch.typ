#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the LogBus snapshot crash on launch",
  priority: 6,
  tags: ("android", "bug"),
  status: done(2026, 9, 13),
)

== AS-IS

`LogBus.entries` is a global `mutableStateOf` created by whichever thread
first touches `LogBus`. When the WAV worker logs during `MainActivity.onCreate`
while Compose is taking its first snapshot, the composition then reads a state
created after that snapshot and crashes:
`IllegalStateException: Reading a state that was created after the snapshot
was taken` at `AppShell.kt:59` through `LogBus.getEntries` (`LogBus.kt:82`).
Observed on the Honor on 2026-09-13 with `am start ... --ez autorun true`
after a force-stop; starting the activity first and firing `autorun` on
`onNewIntent` avoids it, so it is a startup race, not an autorun bug.


== TO-BE

The observable log state exists before any composition reads it, and a
background writer can never race the first read. The Logs screen keeps showing
the mirrored lines, and repeated force-stop + autorun launches are clean.


== Plan

+ Reproduce with `am force-stop` then `am start ... --ez autorun true` a few
  times, reading `adb logcat -b crash`.
+ Initialize `LogBus`'s observable state eagerly on the main thread before
  `setContent`, or replace the raw `mutableStateOf` with a `StateFlow` the UI
  collects; choose the one that removes the race, not just narrows it.
+ Add a JVM test for the ring/update path if the chosen shape allows one.


== Acceptance

+ Ten consecutive force-stop + autorun launches on the Honor produce no
  `LogBus` crash.
+ The Logs screen still renders the buffered lines and Clear still empties it.


== Outcome

- `LogBus.entries` is now a `StateFlow` (`_entries` updated on the main
  thread) instead of a raw `mutableStateOf`, so the observable state has no
  snapshot-creation ordering and a background writer cannot race the first
  composition read. No `MainActivity` change was needed; the Logs section
  collects the flow with `collectAsState`.
- Verified on the Honor (BMH-AN10): ten consecutive `am force-stop` +
  `am start --ez autorun true` launches produced no crash (`logcat -b crash`
  empty, no `FATAL`), with the WAV probe logging each launch; the Logs screen
  showed the buffered ring and Clear emptied it. `just android-test`,
  `just android-build` and `just check` green.
- Commit c62e462.


== Non-goals

- Reworking the log ring, its capacity or the Logs screen.


== Files

- android/app/src/main/java/com/blustroke/app/LogBus.kt
- android/app/src/main/java/com/blustroke/app/MainActivity.kt
- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt


== Risks

- Compose state read outside composition is easy to hide by moving the race.

