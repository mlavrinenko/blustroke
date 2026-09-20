#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a rolling diarization window",
  priority: 4,
  tags: ("android", "stt", "diarization"),
  status: wip(2026, 9, 20),
  links: related(
    "improve-diarization-quality.typ",
  )[child of the diarization quality umbrella]
    + depends-on("fix-the-speaker-book-and-embedding-aggregation.typ"),
)

== AS-IS

Each finalized segment is diarized alone: the clustering sees only that
segment, so a quiet turn or a short utterance gets weaker context than the
neighbours would give it.


== TO-BE

A ring buffer of the last ~20 s feeds a coalescing diarization worker:
each new submission replaces the pending one, the result relabels every
word whose time falls in the window, and the session book keeps speaker
ids stable across windows. The cost stays bounded by coalescing, and the
window can be turned off without affecting per-segment labeling.


== Plan

+ Keep the recent window of session audio next to the session buffer and
  submit it at each endpoint; a newer submission replaces the pending one.
+ Relabel all words inside the window from the runs, reusing the session
  book and the existing bus update.
+ The window lives in `DiarizationPass` and reuses `SessionAudio`;
  `WINDOW_SECONDS` (20 s, 0 turns the window off) is the switch, and the
  per-segment pass stays the fallback.
+ Unit-test coalescing and window relabeling; measure RTF and label
  stability on the Honor with the mixed fixture.


== Acceptance

+ Words in the window recolor as later passes land and agree with the
  whole-session pass; the worker never queues more than one window; the
  measured RTF stays inside the documented budget on the Honor.


== Non-goals

- Provisional labels for the live partial (make-speaker-colors-live).


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- docs/android-diarization.md
- CHANGELOG.md


== Risks

- Relabeling words the user already read can look like flicker; the window
  must be short enough that only the last utterances change.

