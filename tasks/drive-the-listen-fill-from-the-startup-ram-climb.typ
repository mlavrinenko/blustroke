#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Drive the Listen fill from the startup RAM climb",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
  links: related(
    "show-progress-on-the-listen-button-while-starting.typ",
  )[replaces that task's indeterminate sweep with a measured fill],
)

== AS-IS

The Starting verb wears an indeterminate sweep because the native
`OnlineRecognizer` build reports no percentage. The catalog already carries
each model's measured peak RSS (`memory` in `model-catalog.txt`, 320 MB for
the default zipformer), and the process publishes nothing about its own
climb, so the user sees motion but no measure of how far along the load is.


== TO-BE

The fill is `(VmRSS - baseline) / (peak - baseline)`, sampled four times a
second while the streaming and offline recognizers build: the baseline from
just before the build, the peak the larger of the streaming and second-pass
catalog peaks. The estimate is monotonic, stops at 95%, and falls back to
the sweep when there is no baseline or no room to grow.


== Plan

+ Add `StartupProgress` (pure) and a `VmRSS` reader beside `peakRssMb`, with
  the status-field parser split out and pinned by fixtures.
+ Resolve the second pass before the streaming build so its measured peak
  widens the target; publish the estimate on `DictationBus.State`.
+ Draw the measured fraction, sweeping only when the estimate is null.


== Acceptance

+ While Starting, the button fills from the measured RAM climb and reaches 95% only as the load ends.
+ With no measurable baseline (a warm restart) or no catalog peak, it sweeps instead.
+ `just android-test`, `just android-check` and `just check` are green.
+ The on-device smoothness is the maintainer's to confirm.


== Outcome

- Commit 050cc92 (the measured fill), with the outdatty `android-build`
  re-confirmation and the README tightened back inside its 300-line cap.
- The fill is `(VmRSS - baseline) / (peak - baseline)`, watermarked, floored at
  5% for visibility and capped at 95%; `StartupProgress` and `currentRssMb`
  implement it, and the service polls four times a second across the streaming
  and optional offline builds. The offline plan resolves before the streaming
  build so its catalog peak widens the target.
- `StartupProgressTest` pins the climb, the no-estimate cases and the
  unreadable-RSS hold; `SessionMetricsTest` pins the status parse;
  `DictateStateTest` pins `startingFill`. `just android-test`,
  `just android-check`, `just check` and `just fix-check` are green. The
  on-device smoothness is the maintainer's to confirm.


== Non-goals

- Percentages inside the native recognizer: it has no such hook.


== Files

- android/app/src/main/java/com/blustroke/app/StartupProgress.kt
- android/app/src/main/java/com/blustroke/app/SessionMetrics.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/test/java/com/blustroke/app/StartupProgressTest.kt
- android/app/src/test/java/com/blustroke/app/SessionMetricsTest.kt
- android/app/src/test/java/com/blustroke/app/ui/dictate/DictateStateTest.kt
- android/README.md


== Risks

- `memory` was measured on the target Honor, so a device with a very
  different baseline reaches the ceiling early and holds; the phase flip
  still finishes the bar.
- VmRSS can retain a freed model's pages, which nulls the estimate and
  restores the sweep.

