#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Draw sends into the transcript timeline",
  priority: 7,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    24,
  )[landed in 0805fc1; device render check pending on the Honor],
  links: depends-on("record-sent-keystrokes-in-the-session-timeline.typ"),
)

== AS-IS

- The transcript is one plain string with an optional speaker colour pass
  (`colorizedTranscript`, `ui/dictate/DictateState.kt:317`) rendered by a
  single `Text`; sends have no representation.


== TO-BE

- The view derives its display from the words and the sends: each send
  renders as a distinct inline badge at its clock position, while the stored
  text and every copy, save and export stay word-only. Follow, the jump pill
  and speaker colours keep working.


== Plan

+ Write the merge test first on the pure timeline: a send before the first
  word, between words, after the last, and several in one gap, ordered by
  clock then array order (`just android test`).
+ Extend the transcript builder to emit the interleaved display string and
  its spans; render the badge (background, tint, a keyboard glyph) in
  `Transcript`.
+ Keep `text` untouched for Copy, Save and the diarization export; check the
  placeholder of a session that has sends but no words.
+ Render the states and pass on device (`just android screens`,
  `just device ui`).


== Acceptance

+ Sends appear where they happened and read as distinct from speech; Copy,
  Save and the export carry words only.
+ An event between two words does not break the speaker colours or the
  follow.
+ `just check` is green.


== Non-goals

- Editing events and exporting them.


== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/test/java/com/blustroke/app/


== Risks

- An `AnnotatedString` can tint a badge but not round its corners; if real
  chips are wanted the transcript moves to a paragraph list, so the merge
  must stay pure.

