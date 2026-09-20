#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Improve diarization quality and make its engine a choice",
  priority: 8,
  tags: ("android", "stt", "diarization"),
  status: accepted(2026, 9, 20),
  links: depends-on(
    "add-diarization-engine-choice.typ",
    "fix-the-speaker-book-and-embedding-aggregation.typ",
    "label-late-diarization-results-by-segment-index.typ",
    "re-diarize-the-session-on-demand.typ",
    "add-a-rolling-diarization-window.typ",
    "measure-the-diarization-bundles-on-the-honor.typ",
  ),
)

== AS-IS

The first diarization release ships one hardwired bundle and labels
segments one behind; English quality is poor (voices merge into speaker 1
or stay unlabeled), and there is no way to pick another engine or to
re-run the whole session.


== TO-BE

Several diarization bundles are installable and choosable, the speaker
book aggregates embeddings the way sherpa does, late results are never
dropped, the user can re-diarize the whole session on demand with any
installed engine, a rolling window keeps labels fresh while listening, and
every bundle carries measured numbers on the Honor.


== Plan

+ Land the children: engine choice, speaker book and embedding
  aggregation, late labels by index, on-demand re-diarization, a rolling
  window, and the measurement pass.


== Acceptance

+ English and mixed English/Russian speech diarize into stable speakers on
  the Honor; the user can pick the engine in Settings and re-diarize from
  the Dictate menu; docs/android-diarization.md documents the measured
  numbers per bundle.


== Non-goals

- A second native runtime; Sortformer stays out.


== Files

- tasks/


== Risks

- Quality may stay short of the user's expectation with any of these
  embedders; the measurement pass decides which ones ship.

