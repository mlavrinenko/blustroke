# Android sessions

[android/README.md](../android/README.md) covers the app; this page is the
recorded-session store's layout, lifecycle, retention, privacy and measured
cost.

## What it does

Every Listen session is recorded to the app's private storage by default, so it
survives the process, can be reopened and continued, and can be re-diarized in
full later. **Settings -> Sessions -> Keep recordings** (default on) turns it
off: with the switch off Listen writes no audio at all and creates no
directory, so a user who does not want recordings on the phone pays nothing.
The service reads the switch when a session starts, so a live session keeps the
choice it began with. Recording is best-effort: a write that fails stops the
recording with a log line and dictation continues.

## Storage layout

One directory per session under `filesDir/sessions/<id>/`:

- `audio.pcm` — the captured audio as headerless little-endian 16-bit mono PCM
  at 16 kHz, appended chunk by chunk through a buffered stream (`SessionWriter`),
  so a session of any length costs a fixed block of memory.
- `meta.json` — the sidecar (`SessionJson`, format version 2), written by hand
  because the module ships no JSON library: `id`, `name`, `started` (epoch
  millis), `sampleRate`, `samples`, the transcript `text`, the `words` array
  (`text`, `start`, `end`, `speaker`), the `sends` array (`at`, `label`,
  `outcome`) and the `settings` snapshot the session ran under (`model`,
  `engine`, `cap`, `format`). A `send` records one keystroke the
  session typed at the words' session clock, or that it could not: the outcome
  is `SENT`, `FAILED` or `NO_LINK`. Version 1 files stay readable — they read
  as an empty `sends` — and are rewritten as version 2 on the next save. A
sidecar from before the single-engine switch may carry a retired settings
key: it is read and dropped, so the session still opens. A meta that does
not parse is skipped when the store is listed, not guessed at.

A session can also exist with no audio at all: a keycap or command sent before
Listen opens or continues the store and writes only sends and text, so the
empty `audio.pcm` is a valid session and the row shows `0:00`.

In Dictate, press and hold a word and drag the handles to select a passage.
Tap **Copy** or tap **Share** and choose an app. Both include any send badge
labels in the selection. The full transcript’s **Copy** and **Save** actions
and the diarization export still use only the words. Sends never enter the
stored text.

The id is `session-<startedMillis>`, with a `-2`, `-3` … suffix so two sessions
in the same millisecond never collide. `SessionStore.list()` returns sessions
newest first. The store is plain file I/O, so the JVM tests pin the round-trip,
ordering and deletion without a device.

## Open, continue, New and Close session, Delete all

The Sessions tab lists the store, newest first; each row shows the display name
(or the recording date), the length and the diarization engine it ran under.
Opening the tab from the Dictate session line carries that session's id: its row
scrolls into view and takes a temporary highlight, which fades back after a few
seconds or on the first scroll, so a long list does not bury where the user came
from. A direct open of the tab highlights nothing. Tapping a row opens it into
Dictate — its stored transcript becomes the base and it is marked **Current**;
the next Listen appends to the same `audio.pcm` and continues the same
transcript, so a reopened-and-continued session stays one file and one
transcript. **New session** drops that binding; the next
Listen records a fresh session. **Close session** sits beside it on the Dictate
session line. **Close** keeps the recording and transcript; **Delete** removes
both from the phone. Both clear the screen and drop the binding without
breaking the link. If the mic is live, the service stops recording before it
deletes the session. **Delete all** in Sessions clears every
session directory behind a confirm that names how many recordings leave, and
drops the binding too, so the next Listen records fresh. A New session pressed
during a live session saves the open recording and continues dictation into the
next one, so stored transcripts are append-only.

The binding lives in `SessionCursor`, process-local: it outlives the service
(Stop destroys that) but not the process, so a relaunched app starts fresh
rather than silently reopening the last session. In Sessions, open, rename and delete are
refused while a live session is recording, because the service owns the
transcript and the recording then. Renaming sets a display name (empty restores
the date); deleting removes the directory and, if it was current, drops its
transcript from the screen.

## Batch transcription

A row's menu offers **Transcribe…** when at least one installed offline model
exists. Picking one decodes the whole `audio.pcm` on the service's own worker,
behind a foreground notification, while the live engine stays untouched; a
progress dialog shows the read fraction and **Cancel** stops the pass at its
next window. The file is fed to the same silero segmenter, in the same chunk
size, as a live offline dictation, so the result is the per-segment run's
text; the finished text can be copied or typed to the host through the link.
The pass reads the recording only — it never changes the stored transcript,
its `words` or its settings.

## Retention and privacy

There is no automatic expiry or size cap: a recording stays until the user
deletes it from its own row or clears the store with **Delete all**, and the
switch only stops new writing — it does not touch existing sessions. Disk
growth is therefore the user's to manage, which is why the cost below is
measured.

Recordings live in the app's private `filesDir`, never on shared storage, and
the app has no audio export, playback or sharing path — the diarization export
is text and JSON only. They never leave the phone. The repo's privacy gates
enforce their half of this from the outside: `just privacy-check` rejects every
tracked audio or capture container and live device identifier, and
`just secrets-check` scans the tree (`just secrets-history` audits the history
before a publish). Reading the store back for a measurement needs a debuggable
build and `run-as`, which is what the probe recipes use; the shipped app has no
path that moves a recording off the phone.

## Measurements

Measured on the Honor (BMH-AN10, Android 10).

### Write cost

`just android record-session` records one Listen session from the host-played
two-voice fixture; `just android sessions` then prints its duration, the meta's
sample count and the file's byte count. The captured rate is exactly
16,000 samples/s and 2 bytes/sample:

| run | seconds | samples | audio.pcm | bytes/s |
| --- | --- | --- | --- | --- |
| Honor | 31.9 | 510400 | 1020800 | 32000 |

So an hour of recording is 57,600,000 samples and 115.2 MB (109.9 MiB) on
disk: a session's size follows its audio, and the writer keeps up with the
microphone because it only has to sustain 32 kB/s. Reproduce with:

```
just android samples            # host: synthesize the fixture (once)
just android record-session     # record and print the store
just android sessions           # id, seconds, samples, bytes
```

### Long-session re-diarization

The on-demand pass reads `audio.pcm` through `SessionStore` instead of the
ten-minute RAM buffer the diarization page used to describe, so it covers the
whole recording. `just android rediarize-probe 12` injects a synthetic
12-minute session on the device and drives Sessions -> open -> Listen ->
Re-diarize… with CAM++; on the Honor (cool device) it ran the one global pass
the RAM gate chose (4271 MB free, 384 MB heap class): 730 s of stored audio in
225 s, RTF 0.31, peak RSS 717 MB (+276 MB over the pass's start) and
144/144 words labelled, speakers 1–2. The windowed fallback for a longer
recording measured +241 MB at 30 minutes. Both runs and the reproduce command
are in
[docs/android-diarization.md](android-diarization.md#re-diarizing-a-stored-session);
the probe deletes its injected session and restores the phone's preferences on
exit.

### Batch transcription

The headless hook is the launch extra
`--es transcribesession <id> --es transcribemodel <id>`; only that hook logs
the result as `transcribe probe:` under the probe tag. On the Honor with
`whisper-base-en-int8` over the 42.5 s four-voice fixture stored as one
session: 11 windows, decode RTF 0.28–0.35, peak RSS 576 MB, 402 characters,
and the text is byte-identical to the per-segment offline run over the same
audio (`DIARIZE_MODEL=whisper-base-en-int8 just android diarize-probe`).

## Limits

- No automatic retention or size cap: disk grows at ~115 MB per recording
  hour until the user deletes rows or clears the store.
- The store is the source of truth only once the service closes a session; a
  live session's newest segment is on the bus until the next endpoint or Stop
  writes the meta.
- Recording through the mic is real-time and lossless by construction; a
  dropped write stops the recording rather than shortening the file silently.
- The pass rewrites the stored `words` when it finishes, so a reopened session
  shows the new speakers; it does not change the recorded `settings` snapshot.
