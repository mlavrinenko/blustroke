# Android 2-pass dictation

[android/README.md](../android/README.md) covers the app; this page is the
second-pass mode's design, models and measurements.

## What it does

With the global **Second pass** switched on, each finalized segment is
re-recognized
by an offline sherpa-onnx model that sees the whole utterance, and the better
text replaces the already-typed streaming draft. Live partials keep working:
the draft is typed at the endpoint exactly as before, so the response is never
slower than plain streaming; only the correction waits on the offline decode.
The mode is off by default (no second-pass pick behaves exactly as before)
and is best-effort: a missing or unloadable model logs a warning and streaming
continues.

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
`whisper` encoder + decoder). Four entries are shipped, fetched like any other
(`just android model <id>`, then `just android push-models`):

- `moonshine-base-en-v2` — Moonshine base English int8, 135 MB, MIT code and
  weights. Moonshine's variable-length encoder avoids Whisper's 30 s zero-pad
  (a fixed 500 ms floor) and is ~5x cheaper on 10 s audio, while the Whisper
  paper's own accented-English WER barely moves with model size (tiny 18.8,
  small 19.2), so a bigger Whisper is not the accent lever it looks like.
- `sensevoice-zh-en-int8` — SenseVoice multilingual int8, 228 MB, one file with
  built-in inverse text normalization and language detection over Chinese,
  English, Cantonese, Japanese and Korean.
- `whisper-small-multi-int8` — Whisper small multilingual int8, 358 MB, MIT,
  the quality pick for `en`, `ru` and `zh` and the only shipped 2-pass entry
  that covers Russian. A multilingual Whisper entry receives the active
  device's first language as its `language` hint, so a short or noisy segment
  cannot auto-detect the wrong language; a focused entry keeps its pin.
- `whisper-base-multi-int8` — Whisper base multilingual int8, 153 MB, MIT,
  the lighter Russian option: less than half the download and about a third
  of the decode time of small, with the same coverage and hint rule.
- `whisper-base-en-int8` — Whisper base.en int8, 153 MB, MIT, the focused
  English entry; one language pins `en`, so the hint never applies. Base over
  tiny because normal-English WER still improves with size while the
  accented-English WER the Whisper paper reports is flat (tiny 18.8, small
  19.2); small.en costs 3.7x the download for no accent win, and Moonshine
  base stays the English pick.

Whisper caveats, stated wherever the model is chosen: every segment is
zero-padded to 30 s, so each decode pays the same floor regardless of segment
length; the model hallucinates whole phrases on silence or very short audio
(the 0.1 s minimum segment guard helps); and this sherpa build exposes no
`initial_prompt`, temperature or hotword knob. The latency caveat is real for
the small entry: on the Honor its offline RTF was ~1.19, so in continuous
speech the next utterance often starts before the rewrite lands and the pass
is dropped; the base entry is the lighter choice.

## Measurements

Measured on the maintainer's P30 Pro (Android 10) over the 7.52 s synthetic
English sample, with the streaming int8 zipformer resident:

| model | offline RTF | peak RSS (both models) | init | synthetic sample |
| --- | --- | --- | --- | --- |
| `moonshine-base-en-v2` | ~0.07 | ~655 MB | ~1.0 s | fixed the draft's "blush stroke" to "Blustroke", added the sentence break |
| `sensevoice-zh-en-int8` | ~0.06 | ~624 MB | ~1.7 s | split "Blustroke" differently |

The Whisper entries were measured on the Honor (BMH-AN10, Android 10), each
with the streaming model a device of its languages would run:

| model | sample | streaming resident | offline RTF | peak RSS (both) | init | result |
| --- | --- | --- | --- | --- | --- | --- |
| `whisper-small-multi-int8` | 8.00 s `sample-ru.wav` | T-one Russian | ~1.19 | ~1435 MB | ~2.3 s | fixed "линивую" to "ленивую", added the sentence break; rendered "Blustroke" as "Блюстровок" |
| `whisper-base-multi-int8` | 8.00 s `sample-ru.wav` | T-one Russian | ~0.36 | ~806 MB | ~1.0 s | fixed "линивую", added the sentence break; rendered "Blustroke" as "Блюстрог" |
| `whisper-base-en-int8` | 7.52 s `sample.wav` | int8 zipformer | ~0.27 | ~631 MB | ~1.0 s | fixed "blush stroke" to "Blustroke", added the sentence break |

The streaming draft alone peaked at ~277 MB on the P30 Pro run, so the second
model roughly doubles the resident set; on a 4 GB phone the mode is a
deliberate trade. The accented A/B on the Honor is the maintainer's step; the
procedure is in [android-accuracy.md](android-accuracy.md).

The pass also feeds its model's row measurement: every completed decode reports
its audio and wall time, so an offline model shows this phone's own offline RTF
— `measured here` after a rewrite, `WAV probe` from the probe's pass.

Headless comparison needs no setting change:

```
adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es twopass moonshine-base-en-v2
```

The `twopass <id>` extra runs the WAV probe's second pass with that catalog
entry; the **Second pass** setting is used when it is absent. The probe takes
the active device's first language as the sample (`sample-<tag>.wav`) and as
Whisper's hint, so a `ru`-first device measures with
`--es twopass whisper-base-multi-int8` over `sample-ru.wav`.
