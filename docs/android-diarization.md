# Android diarization

[android/README.md](../android/README.md) covers the app; this page is the
opt-in diarization mode's design, models, costs and measurement.

## What it does

With **Settings -> Diarization** on, every finalized segment is diarized after
its words are typed: the Dictate transcript colors each word by its speaker,
and the overflow menu gains **Copy diarization**, **Save diarization** and
**Re-diarize…**. The mode is off by default, costs the chosen engine's 27–41 MB
download and a measured ~290 MB of resident memory, and changes nothing when
off — no colors, no menu items, no bundle loaded. Colors land one segment late,
because a segment must end before it can be diarized; the words of the
in-progress segment stay uncolored.

## How a segment gets its speakers

The service keeps the last twenty seconds of session audio and submits that
window at the endpoint to one diarization worker; a submission replaces any
window still waiting, so the worker never queues a backlog and the newest
window wins. sherpa-onnx's `OfflineSpeakerDiarization` (pyannote segmentation,
speaker embeddings, fast cosine clustering) returns local speaker runs for the
window, which gives a quiet or short turn its neighbours' context. The app
embeds each of a local speaker's longest runs separately (up to 6 s in total),
averages the normalized vectors, and maps them through a session book of
running cosine centroids: a close match keeps the speaker's number, an
unmatched voice takes the next number while the cap has room, and past the cap
the nearest speaker wins. There is no weak-join band: a voice below the match
threshold is a different speaker, not a doubtful version of an existing one.
The numbers are session-stable, so a voice keeps its color across segments; a
new session starts the book over.

Runs are matched to the words in the window by maximum overlap (the nearest
run edge within 0.25 s when a word falls in a gap, and the segment's dominant
speaker when the word falls between runs), so a later pass can recolor the last
utterances as well as label the newest one. The labels ride the word timeline;
the second pass rewrites the segment's words and keeps the labels.

Live provisional colors — embedding short windows while speech is still open —
are a separate, unaccepted task (`tasks/make-speaker-colors-live.typ`); this
mode is deliberately offline-only.

## Models

Every bundle shares pyannote segmentation 3.0 int8 (1.5 MB, MIT; the
csukuangfj ONNX port) and differs in the speaker-embedding extractor. The
catalog carries four, and **Settings -> Diarization -> Engine** picks one:

- `pyannote-campplus-int8` — CAM++ zh_en advanced (27 MB, Apache-2.0), the
  default: the smallest embedder and the only bilingual one (en + zh).
- `pyannote-eres2net-int8` — ERes2Net-base 200k (39.6 MB, Apache-2.0),
  Mandarin.
- `pyannote-titanet-int8` — TitaNet-small (38.4 MB, CC-BY-4.0), English.
- `pyannote-wespeaker-int8` — WeSpeaker ResNet34-LM (25.3 MB, Apache-2.0;
  VoxCeleb weights CC-BY-4.0), English, pyannote 3.x's own embedder.

Fetch one like any model — `just android model pyannote-campplus-int8`, then
`just android push-models`; `just android probe` does not fetch it, because the
mode is opt-in. The catalog also carries each bundle's engine tuning
(`threshold`, `match`, `min_duration_on`, `min_duration_off`); the documented
defaults apply where a bundle omits them, and the measurement pass replaces
them with per-engine values.

## Settings and the RAM gate

- The switch is refused when the estimated stack — the active model plus the
  second pass plus the chosen engine — would exceed 75% of the device's
  **available** memory; the refusal names both figures. The bundle's figure is
  the measured extra peak RSS below, not a vendor claim.
- **Engine** lists every bundle with its install state and a radio; choosing
  one changes the download and the RAM estimate. Each engine downloads and
  deletes on its own.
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

## Re-diarizing on demand

The Dictate menu carries **Re-diarize…** while diarization is on. It lists the
installed engines; running one reads the session's stored `audio.pcm` through
`SessionStore` and covers the whole recording — the ten-minute RAM buffer is
gone. The service picks the form from the RAM gate: when the recording's float
copy fits a quarter of the app's heap class and the engine plus the copy fit
75% of free memory, one global pass runs with that engine's own clustering;
otherwise the recording is read in 30 s windows through a fresh engine's
session book, and the windows' runs are unioned onto the session clock and
applied through `labelAll`, so every word from the first to the last is
relabelled. The windowed form holds one window at a time, so its peak does not
grow with the session; the screen shows a measured fill for it and an
indeterminate bar for the one pass, and Stop or New session drops the pass at
the next window.

## Measurement

Measured on the Honor (BMH-AN10, Android 10) with the streaming int8 zipformer
resident and no second pass, over the synthetic two-voice fixture:

| run | diarization RTF | per-segment latency | peak RSS | bundle delta | word accuracy |
| --- | --- | --- | --- | --- | --- |
| streaming only | — | — | 282 MB | — | — |
| cap 8 | 0.131 | 0.71–2.36 s | 570 MB | +288 MB | 66/66 (100%) |
| cap 2 | 0.133 | 0.72–2.42 s | 576 MB | +294 MB | 66/66 (100%) |

The table is ERes2Net; the other engines are measured by the open
`tasks/measure-the-diarization-bundles-on-the-honor.typ`. The catalog records
the measured `rtf 0.13` and `memory 290`, the two runs rounded together, and
estimates for the engines that are not measured yet. Reproduce with:

```
just android model pyannote-campplus-int8    # host: fetch a bundle
just android samples                         # host: synthesize the fixture
just android probe                           # build, install, push everything
just android diarize-probe                   # measure the default engine
just android diarize-probe pyannote-titanet-int8 8   # or one engine and cap
```

`just android diarize-probe [BUNDLE] [CAP…]` seeds each cap in turn and
restores the phone's preferences when it exits; the bundle defaults to the
catalog's `default true` engine. The fixture (`scripts/say.sh two`) is three
turns over two voices — English (aiden), Chinese (vivian), English again —
separated by 2.5 s of silence, with a `sample-two-voices.turns` table. The
script launches the WAV probe with `--es wavfile sample-two-voices.wav`, pairs
each logged word with the turn its time falls in, and scores the best mapping
of observed speaker ids to the fixture's.

### Re-diarizing a stored session

`just android rediarize-probe [MINUTES] [BUNDLE]` injects a synthetic stored
session (the fixture repeated, a word every five seconds), drives Sessions ->
open -> Listen -> Re-diarize… on the attached phone, and prints the form, RTF,
peak RSS and label coverage. The store it reads — layout, retention and the
measured write cost — is in
[docs/android-sessions.md](android-sessions.md). On the Honor with CAM++:

| run | form | RTF | peak RSS delta | labels |
| --- | --- | --- | --- | --- |
| 12 min | one pass | 0.31 | +276 MB | 144/144 words, speakers 1–2 |
| 30 min | 30 s windows | 0.32 | +241 MB | 360/361 words, speakers 1–2 |

Both runs label the first and the last words; the 30-minute run's extra word
is one the live recognizer added from the microphone while listening, not a
gap. The one pass reuses the engine's global clustering, so its speaker count
can oversegment a repeated fixture; the windowed form unions runs the session
book numbered, which is stable across windows but can split a turn at a
window edge. The pass is also sensitive to the phone's thermal state: after
an hour of repeated inference the same 12-minute pass measured RTF 0.97, so
treat 0.30–0.32 as the cool-device figure (a cooled-down re-run measured
0.30).

Accuracy here is a fixture contract, not a field guarantee: studio TTS with
clean turn-taking is the easy case. Two renders of one TTS engine do not
separate at all, which is why the fixture uses two voices; overlapping speech
and far-field audio are the hard cases and are not yet measured.

## Limits

- One segment behind: colors cannot appear before the segment ends.
- A later window can recolor words already read; the twenty-second window
  keeps that to the last utterances.
- The whole-session pass reads the recording as it was when it started, so
  audio the microphone appends during the pass keeps its live labels.
- An engine is 27–41 MB on disk and ~290 MB resident, and segmentation costs
  about 0.13x the audio live (0.31–0.32x for a stored-session pass, which
  builds a second engine); the mode is opt-in for that reason.
- `OfflineSpeakerDiarization` reports no overlap labels; two people talking at
  once are attributed to one of them.
- The speaker book's match threshold (0.5) is tuned on the fixture; a real
  field tuning pass is still open.
