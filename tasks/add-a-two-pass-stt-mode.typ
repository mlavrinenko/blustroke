#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a two-pass STT mode",
  priority: 5,
  tags: ("android", "stt"),
  status: blocked(
    2026,
    9,
    18,
  )[implementation landed in 341ac8f; end-to-end device verification by the maintainer pending],
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1]
    + depends-on("add-profiles-per-remote-machine.typ"),
)

== AS-IS

- The streaming transducer's greedy draft is the final text. Accuracy on
  accented speech is limited by the small streaming model, and the catalog's
  only lever is a bigger streaming encoder.

== TO-BE

- A mode where the finalized segment is re-recognized by an offline model that
  sees the whole utterance, and the better text replaces the draft through the
  existing revision path. Streaming partials stay live for feedback, and the
  host-visible churn from a revision (backspaces and retyping) is accepted in
  exchange for the fastest possible response.

== Plan

+ Keep the streamed audio for the current segment and run an offline
+ recognizer on it at the endpoint (sherpa's offline API).
+ Replace the segment with the offline result using the existing snapshot and
+ `Reset` correction path, with the same ordering guarantees as a revision.
+ Ship it as a per-profile setting with an offline model entry in the catalog.
+ Measure the accuracy gain on the maintainer's accented sample and record RTF,
+ memory and the added delay, on the Honor.

== Acceptance

+ With the mode on, the final line measurably beats the streaming draft on the
+ maintainer's sample, and the numbers are recorded.
+ Live partials keep working; the replacement never fights the next utterance.
+ Memory and latency costs are stated, and the mode is off by default.

== Non-goals

- Replacing streaming with offline-only.
- Cloud recognition.

== Files

- android/app/src/main/java/com/blustroke/app/
- android/app/src/main/assets/model-catalog.txt
- android/README.md
- ROADMAP.md

== Risks

- Two recognizers on a 4 GB phone may exceed memory; measure before shipping.
- A late second pass arriving after the next utterance starts would retype the
  wrong text; bound the delay or drop the pass.
