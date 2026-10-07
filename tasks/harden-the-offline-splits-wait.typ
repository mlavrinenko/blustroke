#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Harden the offline split's wait",
  priority: 4,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    8,
  )[split wait is interrupt-correct and info-logged; timeout injectable, with timeout, close and generation tests],
)

== AS-IS

`DiarizationPass.split` wraps `task.get(SPLIT_TIMEOUT_SECONDS)` in
`runCatching`: an `InterruptedException` is swallowed without restoring
the thread's interrupt flag, and the expected 15 s timeout is logged
through `onWarn` as a failure. `SPLIT_TIMEOUT_SECONDS` is private, so no
test drives the timeout path; a close while a split waits and a generation
moved during the wait have no test either.


== TO-BE

The wait is interrupt-correct and honestly logged: an interrupt restores
the flag, a timeout is an info-level fallback, and the timeout is
injectable so tests drive it in milliseconds. A timed-out split returns
null and leaves no queued task behind; a later split on the same pass
still returns runs; a close during the wait and a moved generation behave
as the close path already promises.


== Plan

+ Red tests: a timed-out split returns null and a later split still works;
  a close while a split waits returns null without hanging; a generation
  moved during the wait drops the result.
+ Restore the interrupt flag on `InterruptedException`; log the timeout at
  info, not warn.
+ Make the timeout injectable for tests without widening the public API.
+ `just fix-check` green.


== Acceptance

+ A timed-out split returns null and the queued task is cancelled.
+ A later split on the same pass still returns runs.
+ An interrupt restores the thread's interrupt flag.
+ Tests cover the timeout, close-during-wait and generation-moved cases.
+ `just fix-check` is green.


== Non-goals

- Cancelling a split already inside the diarizer.
- Coalescing split requests latest-only.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/test/java/com/blustroke/app/DiarizationPassTest.kt


== Risks

- A test that waits the real 15 s is slow: the seam must take
  milliseconds.
- `DiarizationPass` is internal: the test seam must not widen the API.

