#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Lower the duplication thresholds to 60",
  priority: 5,
  tags: ("android", "tooling"),
  status: done(2026, 9, 23)[landed in 3540fa2],
)

== AS-IS

`just check-dry-firmware` and `just check-dry-app` both run jscpd at
`-k 70`. Rust already reports 0 clones at 60, so the Rust bar sits above
what the tree needs. Kotlin reports 5 clones / 56 lines (0.18%) at 60:
`peakRssKb` in DictationController and the moonshine MainActivity, the
catalog role-to-path resolver in OfflineSession and SherpaSession, the
bottom-sheet scaffold in DeviceEditor and DevicePicker, the editor-or-Add
tail in CommandsSection and KeysSection, and the layout-session setup in two
FrameTransportTest tests. One real shared shape, one test helper, the rest
chrome that repeats.


== TO-BE

Both arms run at `-k 60`. Every clone the 60 bar reports on either tree is
refactored into a shared helper, with no exclusion or baseline beyond the
vendored sherpa API and Gradle output. The recipe comments,
`.mmz/config.yaml` and CONTRIBUTING.md state 60.


== Plan

+ Measure both arms at 60 and list the clones. Done: Rust 0, Kotlin 5.
+ Extract what they point at: `ProcessMetrics` in `:proto` for `peakRssKb`,
  `ModelFiles` for the role resolver, `SheetScaffold` in `ui/Components.kt`
  for the two device sheets, an `AddButton` for the settings sections, and a
  `switchingSession` helper in FrameTransportTest.
+ Flip both recipes to `-k 60`; update the recipe comments,
  `.mmz/config.yaml` and CONTRIBUTING.md; run `just outdatty-update`.
+ Prove it: `just check-dry` green on the tree, red on a temporarily copied
  block in each tree, then `just android fmt`, `just android lint`,
  `just android test` and `just fix-check`.


== Acceptance

+ `just check-dry` passes with both arms at `-k 60`, the vendored sherpa API
  and `build/` ignored.
+ Injecting a duplicated block into `src/` and into `android/app/src/` makes
  the matching arm fail.
+ The recipe comments, `.mmz/config.yaml` and CONTRIBUTING.md state 60.
+ `just android fmt` and `just android lint` are clean and `just android
  test` passes, including the new `ModelFiles` test.


== Non-goals

- Lowering below 60, or loosening the sherpa/build ignores.
- Behaviour changes: the extracted code keeps the same semantics.


== Files

- Justfile
- .mmz/config.yaml
- CONTRIBUTING.md
- android/proto/src/main/kotlin/com/blustroke/proto/
- android/proto/src/test/kotlin/com/blustroke/proto/
- android/app/src/main/java/com/blustroke/app/
- android/app/src/test/java/com/blustroke/app/
- android/moonshine/src/main/java/com/blustroke/moonshine/


== Risks

- CONTRIBUTING.md sits exactly at its 200-line linecop limit; the threshold
  edit must not add a line.
- The UI extractions touch screens the JVM tests cannot render, so the call
  sites need review by inspection.
- Rust at 60 is 0 clones today, so the Rust arm gets no code change; a future
  edit can still trip the lower bar.

