#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Carry word timestamps from the recognizer into the transcript",
  priority: 6,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[landed in 068575d; probe timeline matches on the Honor],
  links: related(
    "add-opt-in-speaker-diarization.typ",
  )[child of the diarization umbrella],
)

== AS-IS

The vendored sherpa results already carry per-token timestamps
(`OnlineRecognizerResult.timestamps` and the offline equivalent), but the app
reads only `.text`: `SherpaSession.Recognition` is a display string, and
`DictationBus.State.text` is a plain `String`, so nothing downstream can hang
a speaker label on a word. The stream resets at every endpoint, so timestamps
are segment-relative and are lost when the partial folds into the transcript.

== TO-BE

A finalized segment carries an ordered word timeline: word text plus start
and end seconds relative to that segment, built from sherpa tokens and
timestamps (SentencePiece word starts, byte fallback and CJK included). The
timeline rides `DictationBus.State` beside the text and follows every path
that changes text (case normalization, command trigger strip, second-pass
revision, Clear, Undo, seed), with no change to what is typed or shown.

== Plan

+ Define the word-timeline type and the token-to-word grouping as a pure
  function, with unit tests for SentencePiece word starts, byte fallback,
  CJK, empty and single-token cases.
+ Expose tokens and timestamps from `SherpaSession` for the current segment
  and `OfflineSession` for the second pass, and build the word list per
  segment before the stream resets.
+ Thread the per-segment word lists through `DictationService` into
  `DictationBus.State`, updating them on partial, endpoint, revision, Clear
  and Undo while `text` stays byte-identical to today.
+ Cover the timeline in the WAV probe log and confirm on the Honor that
  live dictation is unchanged.

== Acceptance

+ Unit tests pin grouping and every text-changing path; `just android test`
  and `just android lint` are green.
+ On the Honor, every recognized segment publishes a word timeline whose
  words match `state.text`, and off-state output is identical to today.
+ No permission, model or protocol change.

== Non-goals

- Speaker labels and colors (the diarization children).
- Changing the typed text or the wire protocol.

== Files

- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/

== Risks

- Streaming token times are 40 ms-quantized and segment-relative because the
  stream resets per endpoint; a wrong segment offset miscolors words, so pin
  it with a device check.
- A second-pass rewrite replaces the segment text, so its timeline must be
  rebuilt from the offline result rather than kept.

== Outcome

- The timeline lives in `WordTimeline.kt`: `fromTokens` groups sherpa tokens
  (space and `▁` word starts, `<0xXX>` byte fallback decoded to UTF-8, CJK one
  token per word), `reconstruct` mirrors sherpa's space-dropping join,
  `wordsForText` trims a word list to a shortened transcript, and `WordLedger`
  keeps the committed and partial words together.
- `Recognition` carries `words` and `segmentWords`; the session keeps the
  ledger coherent through endpoint, revision, Clear, Undo and a link-restart
  seed, `DictationBus.State` and `RestartCarry` carry the timeline to the
  screen, and the bus gets the same trigger-strip trim the display gets. The
  offline pass returns `OfflineResult(text, words)`, so a rewrite replaces the
  segment's words when the model reported timestamps and keeps the streaming
  ones otherwise.
- Verified on the Honor: the WAV probe logged `timeline: 14 word(s),
  reconstruct matches`. `just check`, `just android test` and `just android
  lint` are green. Committed as 068575d.
