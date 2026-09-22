#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Make speaker colors live",
  priority: 4,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    22,
  )[live layer landed on the diarization worker: 1.5 s windows every second, RMS-gated, embedded through the same extractor and session book with a two-window hold for new voices; provisional runs colour the in-progress words and the accurate pass overwrites them. Measured on the Honor over sample-four-voices.wav (t-one-ru active): live RTF 0.035, 33/37 voiced windows (89%) agreeing with the final labels at cap 8, 16/37 (43%) at cap 2; no extra resident model. Deviations: RMS gate rather than Silero VAD; the layer defaults on behind a Settings switch rather than opt-in, because the measured cost is low and the switch restores first-release behaviour; battery was inferred from RTF, not measured over a long session.],
  links: depends-on(
    "diarize-finalized-segments-with-session-stable-speaker-ids.typ",
    "colorize-words-and-export-diarization-from-the-dictate-screen.typ",
  )
    + related(
      "add-opt-in-speaker-diarization.typ",
    )[child of the diarization umbrella],
)

== AS-IS

The first release labels a segment only after its endpoint, so colors arrive
one segment behind the words (accepted for that release).

== TO-BE

Words in the live partial get a provisional speaker within about two seconds
of speech, later replaced by the accurate offline labels of the same
segment. The provisional layer embeds about 1.5 s windows every second with
the same extractor and clusters them online against the session centroids;
no pyannote pass runs mid-segment, and the layer can be switched off if it
costs too much.

== Plan

+ Gate windows with RMS or Silero VAD and embed them on the diarization
  worker, reusing the extractor and centroids.
+ Implement incremental cosine clustering with the configured cap and a
  hold time for unstable new speakers, publishing provisional labels as
  partials stream.
+ Overwrite provisional labels with the offline pass and measure CPU,
  battery and label accuracy on the Honor; keep it opt-in if the numbers
  disappoint.

== Acceptance

+ Live words recolor within about two seconds and agree with the final
  labels on most words; the cost is recorded; the layer can be turned off
  without affecting the first-release behavior.

== Non-goals

- A new native runtime; Sortformer stays the escape hatch only if measured
  accuracy proves insufficient.

== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt

== Risks

- Without segmentation the boundaries lag and rapid turns confuse labels.
- A sustained embedding cadence costs battery on long sessions.
