#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Keep the controls row still while the model check shows",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
)

== Repro

Launch the app on a cold start (or the headless screenshot run) and watch
Digitize: while `model_checking` shows, the "[No dongle] [Listen] [...]" row
sits higher, and it jumps down the moment the line disappears.


== AS-IS

`DictateScreen` puts `ModelGate` in the bottom `Column` after
`ControlsRow`; the checking, downloading and missing states each add a
child, and the transcript box above (`weight(1f)`) absorbs the height, so
the row and the keycap toolbar move whenever the message appears or
disappears. The line is transient chrome, but it reflows the controls.


== TO-BE

The gate is drawn over the bottom of the transcript box, directly above
the controls row, so the row and the toolbar stay anchored while the
message appears and disappears. Every gate state (checking, downloading,
missing with its Download control) moves together, and no other child
changes position.


== Plan

+ Give `ModelGate` a modifier and align it to the transcript box's bottom
  instead of the bottom Column.
+ Verify the remaining Column children keep their order and that the
  Listen and overflow controls are reachable in every gate state.
+ Render the screen with the headless screenshot loop where the emulator
  is available, as layout evidence.


== Acceptance

+ With the message shown and hidden the controls row is at the same
  position, and the message sits above it over the transcript.
+ No gate state pushes the row or hides the keycap toolbar.
+ just android-check and just check are green; var/screens/dictate.png
  shows the message above a still row.


== Non-goals

- The model mismatch and firmware warnings: they are persistent state, not
  transient chrome, and stay in the flow.


== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt


== Risks

- The long missing-model text can wrap into a tall block over the
  transcript; it sits above the row, not over it, so the controls stay
  tappable, but the screenshot is the check.


== Outcome

- Commit abb3ae8 (the overlay), with the outdatty `android-build`
  re-confirmation.
- `ModelGate` takes a modifier and is rendered at the transcript box's bottom
  edge, so the controls row and keycap toolbar keep their position in the
  checking, downloading and missing states. The mismatch and firmware warnings
  stay in the flow, as the non-goals said.
- `just android-screens` captured var/screens/dictate.png with the missing-
  model gate above a still row; `just android-test`, `just android-check`,
  `just check` and `just fix-check` are green.
