# Android 2-pass dictation

[android/README.md](../android/README.md) covers the app; this page is the
second-pass mode's design, models and measurements.

## What it does

With a profile's **Second pass** set, each finalized segment is re-recognized
by an offline sherpa-onnx model that sees the whole utterance, and the better
text replaces the already-typed streaming draft. Live partials keep working:
the draft is typed at the endpoint exactly as before, so the response is never
slower than plain streaming; only the correction waits on the offline decode.
The mode is off by default (a profile with no second-pass pick behaves exactly
as before) and is best-effort: a missing or unloadable model logs a warning and
streaming continues.

## How the rewrite stays safe

The streaming draft is typed through the dongle's snapshot path, and the link
keeps it as the shadow instead of sending `Reset` (`LinkSession.holdRevision`).
When the offline result arrives, the service asks the session whether the hold
is still open (`revisionHeld`), rewrites the session's committed text in context
(`SherpaSession.reviseSegment`, so case and the surrounding transcript stay
right) and sends the new segment through `LinkSession.revise`: the dongle diffs
it against the held draft, backspaces and retypes only the change, and then
`Reset` closes the segment. A dropped link clears the hold, because after a
reconnect the dongle's own shadow is unproven and a rewrite there could
duplicate text instead of correcting it.

The hold is released the moment the next utterance's first partial is typed:
`LinkSession.update` commits the draft first, so a rewrite can never cross into
the next utterance; a late result is dropped with a log line. A segment that
fired a text command is never re-recognized, because the offline model would
type the spoken trigger again after its steps already ran. Short segments (under
0.1 s) are skipped, and one worker decodes segments serially; a result that is
no longer the newest pass skips itself before decoding.

## Models

The catalog marks an offline model `mode 2pass`; `family` selects the sherpa
config (`moonshine` is encoder + merged decoder, `sense-voice` one model file,
`whisper` encoder + decoder). Two are shipped, fetched like any other entry
(`just android-model <id>`, then `just android-push-models`):

- `moonshine-base-en-v2` — Moonshine base English int8, 135 MB, MIT code and
  weights. Moonshine's variable-length encoder avoids Whisper's 30 s zero-pad
  (a fixed 500 ms floor) and is ~5x cheaper on 10 s audio, while the Whisper
  paper's own accented-English WER barely moves with model size (tiny 18.8,
  small 19.2), so a bigger Whisper is not the accent lever it looks like.
- `sensevoice-zh-en-int8` — SenseVoice multilingual int8, 228 MB, one file with
  built-in inverse text normalization and language detection over Chinese,
  English, Cantonese, Japanese and Korean.

A Whisper entry needs only the same catalog plumbing, but none ships; the
research did not justify it (accent WER flat with size, hallucination on short
segments, no `initial_prompt`/temperature knobs in this sherpa version).

## Measurements

Measured on the maintainer's P30 Pro (Android 10) over the 7.52 s synthetic
English sample, with the streaming int8 zipformer resident:

| model | offline RTF | peak RSS (both models) | init | synthetic sample |
| --- | --- | --- | --- | --- |
| `moonshine-base-en-v2` | ~0.07 | ~655 MB | ~1.0 s | fixed the draft's "blush stroke" to "Blustroke", added the sentence break |
| `sensevoice-zh-en-int8` | ~0.06 | ~624 MB | ~1.7 s | split "Blustroke" differently |

The streaming draft alone peaked at ~277 MB on the same run, so the second
model roughly doubles the resident set; on a 4 GB phone the mode is a
deliberate trade. The accented A/B on the Honor is the maintainer's step; the
procedure is in [android-accuracy.md](android-accuracy.md).

Headless comparison needs no profile edit:

```
adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es twopass moonshine-base-en-v2
```

The `twopass <id>` extra runs the WAV probe's second pass with that catalog
entry; the profile's own **Second pass** setting is used when it is absent.
