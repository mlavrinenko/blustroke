#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Record measured RTF per model on this phone",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    6,
  )[accepted on the Honor: after a live session the T-one row read RTF 0.36 / ~645 MB measured here (zipformer int8 0.26 / 631), a never-run fp32 row read 0.14 / 548 catalog reference; the offline decode is JVM-tested, its device run needs a bonded dongle],
)

== AS-IS

`SessionMetrics` computes a live RTF per session and the status sheet renders
it, but nothing persists it. `StartupTiming` persists init time per
(streaming, second-pass) pair only. The models screen shows the catalog's
`rtf` and `memory`, measured once on the Honor or the P30.


== TO-BE

After a model's first use on this phone, its measured RTF and peak RSS are
stored per model id and shown on the model's row as measured here; the
catalog value stays as a labelled reference until then.


== Plan

+ Add a store keyed by model id (extend `StartupTiming` or add a sibling) with
  JVM tests for the blend and the fallback.
+ Feed it the numbers already measured: the streaming metrics from
  `SessionMetrics.record`, the offline decode's wall time and audio seconds.
+ Show the value and an `~ N s per 10 s of speech` line in `ModelRow`/the
  expanded info, labelling the source (this phone or catalog reference).


== Acceptance

+ After one session on a model, its row shows this phone's own RTF.
+ A never-used model falls back to the catalog number, labelled reference.
+ `just android check` and `just fix-check` are green.


== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/StartupTiming.kt
- android/app/src/main/java/com/blustroke/app/SessionMetrics.kt
- android/app/src/main/java/com/blustroke/app/ui/models/


== Risks

- none
