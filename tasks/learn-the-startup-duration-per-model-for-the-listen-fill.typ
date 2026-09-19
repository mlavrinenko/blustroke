#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Learn the startup duration per model for the Listen fill",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
  links: supersedes("drive-the-listen-fill-from-the-startup-ram-climb.typ"),
)

== AS-IS

The Starting fill is driven by the process's RAM climb, which only becomes
measurable once the recognizer build starts. Before that (link connect,
catalog, file checks) and whenever the baseline is unusable (a warm restart
whose freed model pages were not returned), the button falls back to an
indeterminate sweep, so the user sees the bar pulse before it ever advances.


== TO-BE

`StartupTiming` stores, per streaming + second-pass pair in the app's
`SharedPreferences`, an EWMA of how long a successful start took. The fill is
`elapsed / learned`, floored for visibility and capped at 95%, from the
Starting entry, link connect included; the first start of a pair uses the
target's measured 3 s model init. The RAM estimator and its sweep-only
fallback go away.


== Plan

+ Add `StartupTiming` (SharedPreferences) and the pure `blendStartupMs` /
  `startupFill` with unit tests.
+ Publish the time fill from the service, recording the duration on success;
  reorder the worker so the poller starts before `connectLink`.
+ Delete the RAM estimator and draw the fill smoothly between samples.


== Acceptance

+ From the first frame of Starting the button fills against the learned duration; no sweep on a repeat start.
+ A successful start blends its duration (quarter weight) into the stored estimate.
+ `just android-test`, `just android-check` and `just check` are green.
+ The on-device feel is the maintainer's to confirm.


== Outcome

- Commit c541262 (the learned duration), with the outdatty `android-build`
  re-confirmation.
- `StartupTiming` persists a quarter-weight EWMA per streaming + second-pass
  pair in the app's `SharedPreferences`; a fresh pair fills against the
  measured 3 s model init, and every successful start records the whole
  Starting duration, link included, from `startedAtMs`.
- The RAM estimator, `StartupProgress` and `currentRssMb` are gone; the wash
  chases each 250 ms sample with `animateFloatAsState`. `StartupTimingTest`
  pins the blend, the clamps and the fill; `just android-test`,
  `just android-check`, `just check` and `just fix-check` are green. The
  on-device feel is the maintainer's to confirm.


== Non-goals

- Per-phase durations (link vs recognizer): the stored number is the whole Starting phase.


== Files

- android/app/src/main/java/com/blustroke/app/StartupTiming.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/SessionMetrics.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/test/java/com/blustroke/app/StartupTimingTest.kt
- android/README.md


== Risks

- The stored duration includes the link connect, so a one-off cold scan makes
  the next fill slightly slow; the quarter-weight blend absorbs it.
- A brand-new model pair has one rough run against the 3 s default before the
  estimate is learned.

