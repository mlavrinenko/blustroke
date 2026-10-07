#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Tighten the overlap word edges",
  priority: 4,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    8,
  )[coverage decides overlap words; touching spans stay separate; tests on both sides of the rule],
)

== AS-IS

`labelWords` marks a word overlap and drops its speaker when the word
intersects a concurrent span at all, so a word 90% inside one voice goes
uncoloured. `overlapSpans` merges two spans that merely touch
(`span.start <= last.end`), so adjacent spans read as concurrent.


== TO-BE

A word keeps its speaker when a single run covers strictly more of it than
the concurrent span does; only a word the concurrence covers at least as
much of is overlap/uncertain. Spans that only touch are not merged. The
underline's look is unchanged.


== Plan

+ Red tests: a word mostly in one run keeps its speaker; a word mostly in
  the concurrence is overlap; two touching spans stay separate.
+ Compare coverages in `labelWords`; change the merge to a strict `<`.
+ `just fix-check` green.


== Acceptance

+ A word whose best run covers more than the concurrent span keeps that
  speaker and is not marked overlap; one whose concurrence dominates is
  overlap.
+ Touching spans stay separate.
+ `just fix-check` is green.


== Non-goals

- The underline's look: overlap stays uncoloured and underlined.
- Word-level splitting inside a unit for no-time decoders.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/Overlap.kt
- android/app/src/test/java/com/blustroke/app/OverlapTest.kt
- android/app/src/test/java/com/blustroke/app/WordTimelineTest.kt


== Risks

- The live layer tiles its runs, so a tiled boundary is not a concurrence;
  nothing may change there.
- A strict merge must keep chained overlaps merged.

