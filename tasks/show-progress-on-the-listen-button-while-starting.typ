#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Show progress on the Listen button while Starting",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
)

== AS-IS

The Listen button reads `Starting` as a static word while the service loads
the recognizer: `DictationService.startListening` sets `Phase.STARTING`, and
`runSession` builds `SherpaSession` and only then flips to `LISTENING`. The
native model build is seconds long on the target and reports no percentage,
so the frozen word is the only feedback besides the notification.


== TO-BE

While the Starting verb holds, the button carries a translucent wash that
sweeps left to right and restarts, clipped to the button's shape and drawn in
the label's colour so the word stays crisp. The motion is indeterminate by
design: it says "working", never a false completion.


== Plan

+ Add the pure `startingProgressVisible` predicate and pin it with a unit test.
+ Draw the wash over the Listen button only for the Starting verb.
+ Leave the other verbs and the disabled state untouched.


== Acceptance

+ The Listen button sweeps while Starting, and not for Listen, Listening or Paused.
+ `just android-test`, `just android-check` and `just check` are green.
+ The on-device look is the maintainer's to confirm.


== Outcome

- Commit cd7ac11 (the sweep), with the outdatty `android-build` re-confirmation.
- `startingProgressVisible(ListenVerb)` gates the wash; `StartingWash` draws an
  indeterminate 1100 ms fill with `drawBehind`, clipped to `ButtonDefaults.shape`
  and painted in the label's own colour so the word stays crisp.
- `DictateStateTest` gains `the starting wash fills only the starting verb`;
  `just android-test`, `just android-check`, `just check` and `just fix-check`
  are green. The on-device look is the maintainer's to confirm.


== Non-goals

- A determinate percentage: the native recognizer build reports none.


== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/test/java/com/blustroke/app/ui/dictate/DictateStateTest.kt


== Risks

- The sweep is indeterminate, so it restarts until LISTENING replaces it rather
  than reaching 100%.

