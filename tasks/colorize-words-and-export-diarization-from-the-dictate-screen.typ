#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Colorize words and export diarization from the Dictate screen",
  priority: 6,
  tags: ("android", "stt", "diarization"),
  status: accepted(2026, 9, 20),
  links: depends-on(
    "diarize-finalized-segments-with-session-stable-speaker-ids.typ",
  )
    + related(
      "add-opt-in-speaker-diarization.typ",
    )[child of the diarization umbrella],
)

== AS-IS

`DictateScreen.Transcript` renders one `Text` of the bus string, and the
overflow menu holds Copy, Save, Clear, Undo and Unload behind boolean
enables. Save writes the plain transcript through
`CreateDocument("text/plain")` as `blustroke-transcript-...txt`.

== TO-BE

With diarization on, the transcript is an `AnnotatedString` whose words are
colored by speaker from the configured palette, with unlabelled partials in
the default color and eight semantic palette tokens that follow the theme.
The overflow gains Copy diarization and Save diarization, enabled only when
labels exist; both emit the selected format (speaker-labelled text by
default, JSON with per-segment start, end, speaker and text), and a format
registry keeps RTTM and friends one implementation away. With diarization
off, nothing changes: no colors, no items.

== Plan

+ Add the export registry and the plain-text and JSON serializers as pure
  functions with round-trip tests.
+ Render the transcript from the word timeline and speaker runs as an
  `AnnotatedString`, adding palette tokens to `DesignTokens` and validating
  contrast; leave the follow and jump logic untouched.
+ Add the two menu items, the `blustroke-diarization-...` file name, the
  clipboard and `CreateDocument` wiring, toasts, and locale strings.
+ Capture the enabled state in the emulator screenshots and review the PNGs
  with Pillow.

== Acceptance

+ On the Honor, a two-speaker dictation shows two colors, Copy diarization
  pastes the selected format, and Save writes a file whose contents
  round-trip through the parser in tests.
+ With the toggle off, the screen and menu are exactly today's.
+ Every new string exists in en, ru and zh; `just android lint`,
  `just android test` and `just check` are green.

== Non-goals

- Editing speaker names.
- Live colors, RTTM, and exporting raw audio.

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/java/com/blustroke/app/ui/DesignTokens.kt
- android/app/src/main/java/com/blustroke/app/DiarizationExport.kt (new)
- android/app/src/main/res/values/strings.xml

== Risks

- Custom themes can make palette colors unreadable; reuse `ColorContrast`
  and keep a floor for the fixed palette.
- A long colored transcript can slow recomposition; rebuild the annotated
  string only when the timeline or labels change.
