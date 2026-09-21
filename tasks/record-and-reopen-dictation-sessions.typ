#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Record and reopen dictation sessions",
  priority: 8,
  tags: ("android", "sessions", "diarization"),
  status: done(
    2026,
    9,
    22,
  )[All five children are done: stream-session-audio-to-app-storage, persist-the-session-transcript-and-words, add-a-sessions-screen, re-diarize-from-the-stored-recording and document-and-measure-session-storage. A session is recorded to app-private storage, listed and reopened from the Sessions tab, continued into the same audio.pcm and transcript, and re-diarized in full from the stored file; layout, retention and the Honor's write cost are in docs/android-sessions.md.],
  links: depends-on(
    "stream-session-audio-to-app-storage.typ",
    "persist-the-session-transcript-and-words.typ",
    "add-a-sessions-screen.typ",
    "re-diarize-from-the-stored-recording.typ",
    "document-and-measure-session-storage.typ",
  ),
)

== AS-IS

A Listen session is ephemeral: the transcript lives on the bus and the
audio only in RAM (a 12 s per-segment buffer for the second pass, and a
ten-minute `SessionAudio` for re-diarization when diarization is on). Stop
drops both, and re-diarizing a long session keeps the old labels before the
ten-minute cut.


== TO-BE

Every Listen session is written to app-private storage with its audio, its
transcript and its word timeline; a Sessions tab lists them, opens one into
Dictate, continues it or starts a new one; and re-diarization covers the
whole stored session with bounded memory.


== Plan

+ `stream-session-audio-to-app-storage.typ`: write 16-bit PCM as it arrives.
+ `persist-the-session-transcript-and-words.typ`: metadata and load.
+ `add-a-sessions-screen.typ`: the fourth tab, open/continue/new/rename/delete.
+ `re-diarize-from-the-stored-recording.typ`: full coverage from the file.
+ `document-and-measure-session-storage.typ`: docs, privacy and numbers.


== Acceptance

+ Every child is done and the umbrella's links resolve.
+ A session recorded, stopped, reopened and continued keeps one audio file
  and one transcript.


== Non-goals

- Audio export, playback or sharing.
- Cloud sync.


== Files

- tasks/record-and-reopen-dictation-sessions.typ


== Risks

- Disk growth from always-on recording; retention and a delete-all are in
  the storage child.
- Recordings are speech: app-private only, never exported or committed.

