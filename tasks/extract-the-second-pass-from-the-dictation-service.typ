#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Extract the second pass from the dictation service",
  priority: 4,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    18,
  )[JVM ordering tests; probe RTF 0.070/0.063, no catalog drift],
  links: related(
    "add-a-two-pass-stt-mode.typ",
  )[same revision path and session state],
)

== AS-IS

- `DictationService` owns the 2-pass machinery inline: the
  `OfflineSession`, its executor, the pass sequence guard, the per-segment
  audio buffer, submission and the revision application, together with the
  microphone loop, the link session and the command path.
- Hotwords shipped into `SherpaSession` and the per-device store instead of
  this class, but the 2-pass ordering rules (one pass in flight, stale
  results dropped, the rewrite applied once) still have no JVM test because
  they sit behind the Android service.


== TO-BE

- A `SecondPass` unit owns the offline session, its single worker, the
  sequence bookkeeping and the audio buffer, and exposes a small API such as
  `submit(samples, onResult)` and `close()`.
- The service keeps only the endpoint decision (when to submit, what audio,
  whether a command fired) and the revision application, where the link and
  the streaming session already live.
- The ordering rules are covered by a JVM test that injects a fake decoder,
  with no Android runtime.

The API, fixed before coding:

```kotlin
interface OfflineDecoder {                // OfflineSession implements it; tests fake it
    fun transcribe(samples: FloatArray): String
    fun release()
}

class SecondPass(decoder, clock, onLog, onWarn) {
    fun append(chunk: FloatArray)              // per captured chunk, capped at the segment limit
    fun submit(onResult: (String) -> Unit)     // held endpoint: decode the buffered segment
    fun drop()                                 // unheld endpoint: forget the segment's audio
    fun invalidate()                           // clear/undo: drop the buffer, stale in-flight results
    fun close()                                // queue the release behind the in-flight decode
    companion object { fun build(modelDir, entry, clock, onLog, onWarn): SecondPass? }
}
```

Every field or method gets one home. Into `SecondPass.kt`: `secondPass`,
`passExecutor`, `passSeq`, `latestPassSeq`, `segmentAudio`, `drainAudio`,
`submitSecondPass`, `SECOND_PASS_MIN_SAMPLES`, `MAX_SEGMENT_CHUNKS`, the
`OfflineSession.build` call and the RTF log line. Staying in `DictationService`:
`commandFired`, `Published.hold`, `applyRevision`, the endpoint branch that
chooses `submit` or `drop`, the clear/undo calls to `invalidate`, and
`buildSecondPass`'s model resolution and missing-file check.


== Plan

+ Cut the seams: decide what moves (executor, offline session, seq guards,
  audio buffering) and what stays (draft hold, `applyRevision`'s link and
  session calls); write the chosen API in the task before coding.
  Check: the plan names each field and method's new home.
+ Move the machinery into `SecondPass.kt` behind an interface the test can
  fake; keep `DictationService` behaviour identical, including the
  no-link and stop paths.
  Check: `just android-test` and a live log show the same `2pass:` lines.
+ Add the JVM test: a stale submission never calls back, a newer submission
  supersedes a running one, and close waits for the in-flight decode.
  Check: the test fails before the new ordering code, passes after.
+ Re-run the WAV probe A/B and confirm the RTF/RSS numbers match the ones
  already recorded. Check: no drift in the catalog comment.


== Acceptance

+ `DictationService` no longer owns the executor, the `OfflineSession` or
  the sequence counters; the new unit's API is small enough to state in one
  paragraph.
+ A JVM test pins the ordering: latest submission wins, stale results are
  dropped, close releases after the in-flight decode.
+ `just check` and `just fix-check` are green, and the probe's recorded
  numbers are unchanged.
+ No behaviour change: the revision protocol in `LinkSession` and
  `SherpaSession` is untouched.


== Non-goals

- Changing the snapshot/Reset revision protocol.
- A new setting or model; this is a move, not a feature.


== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/test/java/com/blustroke/app/


== Risks

- Moving state across threads is where races hide; keep every touch of the
  offline session on its worker and every link touch on the sender, exactly
  as today, and let the test prove it.

