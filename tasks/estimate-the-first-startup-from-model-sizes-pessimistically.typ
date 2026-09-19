#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Estimate the first startup from model sizes, pessimistically",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
  links: related(
    "learn-the-startup-duration-per-model-for-the-listen-fill.typ",
  )[refines the flat 3 s default that task left],
)

== AS-IS

A model pair with no learned duration fills against a flat
`StartupTiming.DEFAULT_MS` of 3 s. The catalog already carries each entry's
download size (`size` in `model-catalog.txt`), so the one unlearned run of a
265 MB fp32 or a Whisper pair uses the same default as the 73 MB shipped
zipformer, and a slower model can outlive the bar.


== TO-BE

The unlearned default is `STARTUP_BASE_MS + total model MB * STARTUP_MS_PER_MB`,
deliberately above the target's measured init rate (~41 ms/MB for the shipped
zipformer) so the estimate errs long: the bar lags a fast load rather than
sitting at 95% through a slow one. A successful start still replaces it.


== Plan

+ Add the pure `defaultStartupMs(sizeMb...)` with its rate and base pinned by
  a unit test.
+ Use it in the service for both models of the pair.
+ Keep the learned blend and the fill guards unchanged.


== Acceptance

+ An unlearned pair's default scales with the summed model sizes and is clamped to the sane maximum.
+ The rate stays above the measured ~41 ms/MB, so the default errs long.
+ `just android-test`, `just android-check` and `just check` are green.


== Outcome

- Commit 1e1c312 (the size-scaled default), with the outdatty `android-build`
  re-confirmation.
- `defaultStartupMs(sizeMb...)` is `STARTUP_BASE_MS + total MB * STARTUP_MS_PER_MB`
  (2 000 ms and 60 ms/MB), clamped to `STARTUP_MAX_MS`; the service sums the
  streaming and second-pass catalog sizes.
- `StartupTimingTest` pins the anchor (73 MB must exceed the measured ~3.0 s),
  the pair sum and the clamp. `just android-test`, `just android-check`,
  `just check` and `just fix-check` are green.


== Non-goals

- Per-family rates: the .ort second-pass models load cheaper per MB than the
  .onnx ones, but the default lives one run and the first success replaces it.


== Files

- android/app/src/main/java/com/blustroke/app/StartupTiming.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/StartupTimingTest.kt


== Risks

- The summed pair overestimates a fast-loading second pass, so its first
  unlearned run fills slowly; the learned value fixes it thereafter.

