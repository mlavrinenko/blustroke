#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add opt-in speaker diarization",
  priority: 8,
  tags: ("roadmap",),
  status: done(
    2026,
    9,
    20,
  )[v1 shipped: Settings -> Diarization (bundle install, RAM gate, cap, colors, format), per-segment diarization with session-stable ids, colored Dictate words and Copy/Save diarization. Measured on the Honor (RTF 0.13, ~290 MB incremental, 66/66 words on the two-voice fixture) and documented in docs/android-diarization.md. Live colors stay the proposed related child; far-field and Russian quality are documented as unmeasured limits, not shipped claims.],
  links: depends-on(
    "carry-word-timestamps-from-the-recognizer-into-the-transcript.typ",
    "add-the-diarization-models-and-a-diarization-settings-section.typ",
    "diarize-finalized-segments-with-session-stable-speaker-ids.typ",
    "colorize-words-and-export-diarization-from-the-dictate-screen.typ",
    "measure-and-document-diarization-on-the-honor.typ",
  ),
)

== AS-IS

A dictation transcript is one undifferentiated string: the app cannot tell
voices apart, and the vendored sherpa build's offline diarizer
(`OfflineSpeakerDiarization`) and speaker embeddings sit unused beside the
recognizers the app does use.

== TO-BE

An opt-in mode labels each transcript word with a session-stable speaker,
colors those words on the Dictate screen from a user-editable palette, and
exports the labelled transcript in a selectable format. It is off by
default, refused with a reason when the device lacks RAM, and app-only: the
typed text and the wire protocol are untouched.

== Plan

+ Land the children one WIP at a time, in dependency order.
+ Keep ROADMAP.md the durable map and this umbrella ordering the work.

== Acceptance

+ Every child is closed or carries a recorded reason it was dropped.
+ On the Honor, enabling the mode colors and exports a two-speaker
  dictation; with it off, dictation and the menu are exactly as before.
+ `mt graph` shows the children under this umbrella.

== Non-goals

- True streaming diarization; a proposed child covers live colors.
- Overlap handling and a second diarizer.

== Files

- android/
- tasks/

== Risks

- Far-field and Russian quality is unmeasured until the measurement child.
