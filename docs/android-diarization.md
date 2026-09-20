# Android diarization

[android/README.md](../android/README.md) covers the app; this page is the
opt-in diarization mode's design, models, costs and measurement.

## What it does

With **Settings -> Diarization** on, every finalized segment is diarized after
its words are typed: the Dictate transcript colors each word by its speaker,
and the overflow menu gains **Copy diarization** and **Save diarization**. The
mode is off by default, costs a 41 MB download and a measured ~290 MB of
resident memory, and changes nothing when off — no colors, no menu items, no
bundle loaded. Colors land one segment late, because a segment must end before
it can be diarized; the words of the in-progress segment stay uncolored.

## How a segment gets its speakers

The service buffers each segment's PCM (the same buffer the second pass uses)
and submits it at the endpoint to one diarization worker. sherpa-onnx's
`OfflineSpeakerDiarization` (pyannote segmentation, speaker embeddings, fast
cosine clustering) returns local speaker runs for that segment. The app embeds
each local speaker's longest runs (up to 6 s) again and maps them through a
session book of running cosine centroids: a close match keeps the speaker's
number, a weak one joins the nearest speaker without creating a new one, and
past the cap the nearest speaker wins. The numbers are session-stable, so a
voice keeps its color across segments; a clear or a new session starts the
book over.

Runs are matched to the segment's words by maximum overlap (the nearest run
edge within 0.25 s when a word falls in a gap), the labels ride the word
timeline, and a result whose next segment has already started is dropped with
a log line. The second pass rewrites the segment's words and keeps the labels.

Live provisional colors — embedding short windows while speech is still open —
are a separate, unaccepted task (`tasks/make-speaker-colors-live.typ`); this
mode is deliberately offline-only.

## Models

The catalog carries one `[diarization <id>]` bundle:

- `pyannote-eres2net-int8` — pyannote segmentation 3.0 int8 (1.5 MB, MIT; the
  csukuangfj ONNX port) plus 3D-Speaker ERes2Net-base 200k embeddings
  (39.6 MB, Apache-2.0), 41 MB total.

ERes2Net over the lighter CAM++/TitaNet picks because the phone has the
memory headroom the gate checks, and segmentation dominates the CPU cost
either way. Fetch it like any model — `just android model
pyannote-eres2net-int8`, then `just android push-models`; `just android probe`
does not fetch it, because the mode is opt-in.

## Settings and the RAM gate

- The switch is refused when the estimated stack — the active model plus the
  second pass plus the bundle — would exceed 75% of the device's **available**
  memory; the refusal names both figures. The bundle's figure is the measured
  extra peak RSS below, not a vendor claim.
- **Speakers** caps the session book at 2–8 (default 8). Past the cap a new
  voice joins its nearest speaker instead of failing.
- **Colors**: eight slots, each defaulting to a palette checked for WCAG AA
  contrast against the current theme surface; a custom hex below 4.5:1 is
  refused, and **Reset colors** returns to the defaults.
- **Export format**: `text` (`Speaker 1: …` lines) or `json`, a pretty
  `blustroke-diarization` document with the sorted `speakers` and per-turn
  `start`, `end`, `speaker` and `text`. Both use the session clock — seconds
  from the start of dictation — and both come from one registry, so another
  format is one entry plus its serializer.

Copy and Save diarization are disabled until at least one word carries a
label. **Stop listening** clears the transcript, so export while listening.

## Measurement

Measured on the Honor (BMH-AN10, Android 10) with the streaming int8 zipformer
resident and no second pass, over the synthetic two-voice fixture:

| run | diarization RTF | per-segment latency | peak RSS | bundle delta | word accuracy |
| --- | --- | --- | --- | --- | --- |
| streaming only | — | — | 282 MB | — | — |
| cap 8 | 0.131 | 0.71–2.36 s | 570 MB | +288 MB | 66/66 (100%) |
| cap 2 | 0.133 | 0.72–2.42 s | 576 MB | +294 MB | 66/66 (100%) |

The catalog records the measured `rtf 0.13` and `memory 290`, the two runs
rounded together. Reproduce with:

```
just android model pyannote-eres2net-int8   # host: fetch the bundle
just android samples                        # host: synthesize the fixture
just android probe                          # build, install, push everything
just android diarize-probe                  # measure the attached phone
```

`just android diarize-probe` seeds each cap in turn and restores the phone's
preferences when it exits. The fixture (`scripts/say.sh two`) is three turns
over two voices — English (aiden), Chinese (vivian), English again — separated
by 2.5 s of silence, with a `sample-two-voices.turns` table. The script
launches the WAV probe with `--es wavfile sample-two-voices.wav`, pairs each
logged word with the turn its time falls in, and scores the best mapping of
observed speaker ids to the fixture's.

Accuracy here is a fixture contract, not a field guarantee: studio TTS with
clean turn-taking is the easy case. Two renders of one TTS engine do not
separate at all, which is why the fixture uses two voices; overlapping speech
and far-field audio are the hard cases and are not yet measured.

## Limits

- One segment behind: colors cannot appear before the segment ends.
- The bundle is 41 MB on disk and ~290 MB resident, and segmentation costs
  about 0.13x the audio; the mode is opt-in for that reason.
- `OfflineSpeakerDiarization` reports no overlap labels; two people talking at
  once are attributed to one of them.
- The speaker book's match threshold (0.5) is tuned on the fixture; a real
  field tuning pass is still open.
