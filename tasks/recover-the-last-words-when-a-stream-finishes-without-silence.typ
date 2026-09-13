#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Recover the last words when a stream finishes without silence",
  priority: 6,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 13),
)

== AS-IS

Streaming models have a finite right context, and `SherpaSession.finish()`
calls `inputFinished()` on the raw tail. On the Honor the T-one reference clip
lost its opening word and the whole `давай я жду` tail, and the bilingual
clip lost the closing `意思啊`; feeding one second of silence before
`inputFinished` recovered the tail. The WAV probe and a Stop mid-sentence both
flush with no trailing silence, so the last words can be dropped for every
streaming entry.


== TO-BE

`finish()` feeds a bounded silence tail before flushing, sized to cover a
streaming model's right context, so a flushed stream keeps its final words.
Live partials are unchanged and the added Stop latency is bounded and stated.


== Plan

+ Add a silence pad in `SherpaSession.finish()` before `inputFinished()`,
  as a named constant with the reason.
+ Re-run the T-one and bilingual reference clips through the WAV probe and
  confirm the missing tails appear.
+ Measure the added Stop latency on the Honor and record it.


== Acceptance

+ The T-one and bilingual reference clips transcribe their full tails through
  the WAV probe.
+ The added latency on stop is measured and under the stated bound.
+ Live dictation partials and endpoint behaviour are unchanged.


== Non-goals

- Adding punctuation or a second pass.


== Files

- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/README.md


== Risks

- A pad that is too long delays Stop; too short does not cover every model.
- A pad fed to the live stream could be mistaken for audio by endpoints.

