#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Show the jump pill whenever the transcript is not at the bottom",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
  links: related(
    "rebuild-the-dictate-screen.typ",
  )[the pill this changes came from that screen rebuild],
)

== AS-IS

The transcript shows the `Jump to latest (n)` pill only when the user has
scrolled away from the bottom *and* unseen words arrived since
(`!follow.following && follow.unseen > 0` in `Transcript`,
DictateScreen.kt). Scroll up with no new speech and the way back to the live
edge is invisible, even though the follow state already knows the transcript
is not at the bottom.


== TO-BE

The pill is visible whenever the transcript is not at the bottom
(`!following`), whether or not words arrived while reading. The `(n)` count
still reports only words added while the user was reading — with none, the
pill reads `Jump to latest` and no count. Reaching the bottom or Clear hides
it as before.


== Plan

+ Add a pure visibility predicate beside the other `TranscriptFollow` helpers
  and pin it with a unit test.
+ Render the pill on that predicate and omit the count element when the
  unseen count is zero.
+ Leave the follow and scroll behavior unchanged.


== Acceptance

+ After scrolling up with no new speech, the `Jump to latest` pill is
  visible.
+ It shows `(n)` only when n unseen words arrived; zero shows no count.
+ Scrolling to the bottom or Clear hides it.
+ `just android-test` and `just check` are green.


== Outcome

- Commit 4c2056a (the pill), with the outdatty `android-build` re-confirmation.
- `jumpPillVisible(TranscriptFollow)` is now the gate: it is `!following`, so
  any scroll away from the bottom shows the pill even when no words arrived.
  `JumpPill` renders the count `Text` only while `count > 0`, so the zero case
  shows the `Jump to latest` label alone.
- `DictateStateTest` gains `the jump pill follows the position, not the unseen
  count`; `just android-test`, `just check` and `just fix-check` are green. The
  on-device look is the maintainer's to confirm.

== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/test/java/com/blustroke/app/ui/dictate/DictateStateTest.kt


== Risks

- none
