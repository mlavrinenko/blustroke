# Android diarization

[android/README.md](../android/README.md) covers the app; this page is the
opt-in diarization mode's design, models, costs and measurement.

## What it does

With **Settings -> Diarization** on, every finalized segment is diarized after
its words are typed: the Dictate transcript colors each word by its speaker,
underlines a word two speakers cover at once as overlap/uncertain, and the
overflow menu gains **Copy diarization**, **Save diarization** and
**Re-diarize…**. Off by default, it costs the chosen engine's 28–42 MB download
and 185–350 MB extra resident memory, and changes nothing when off. **Live
colours** (the default) gives words still being recognized a provisional colour
within about two seconds; off, they stay uncoloured until the segment ends.

## How a segment gets its speakers

The service keeps the last twenty seconds of session audio and submits that
window at the endpoint to one diarization worker; a submission replaces any
window still waiting, so the worker never queues a backlog. sherpa-onnx's
`OfflineSpeakerDiarization` (pyannote segmentation, speaker embeddings, fast
cosine clustering) returns local speaker runs with the neighbours' context.
The app embeds each local speaker's longest runs separately (up to 6 s),
averages the normalized vectors, and maps them through a session book of
running cosine centroids: a close match keeps the speaker's number, an
unmatched voice takes the next number while the cap has room, and past the cap
the nearest speaker wins. The numbers are session-stable, so a voice keeps its
color across segments; a new session starts the book over.

Attribution is the runs', not a span heuristic: a word takes the speaker of the
run its token times overlap most, and a word inside a region where two
speakers' runs concur is marked overlap/uncertain, never guessed onto one of
them. A word in a short gap falls to the nearest run edge, because the
segmentation is quantised; beyond that it stays unlabelled. A family without
token times — the pinned Whisper and Moonshine exports — decodes a run's
exclusive audio and a shared stretch once, each as one word spanning its
unit, so shared audio is never read twice. The labels ride the word timeline.

Live colours run a cheaper layer: every second the last 1.5 s of speech is
embedded through the same session book and published as a provisional run. A
window counts as speech only after the RMS floor and the bundle's Silero VAD,
so room tone never reaches the extractor. Any new voice, the first included,
is held for two matching windows; a known voice is named at once. The run
colours the in-progress words and rides into the segment, where the accurate
pass overwrites it; Clear and Undo drop it with the worker.

## Models

Every bundle shares pyannote segmentation 3.0 int8 (1.5 MB, MIT; the
csukuangfj ONNX port) and a Silero VAD (0.6 MB, MIT) for the live gate, and
differs in the speaker-embedding extractor. The catalog carries four, and
**Settings -> Diarization -> Engine** picks one:

- `pyannote-campplus-int8` — CAM++ zh_en advanced (27 MB, Apache-2.0), the
  default: the smallest embedder and the only bilingual one (en + zh).
- `pyannote-eres2net-int8` — ERes2Net-base 200k (39.6 MB, Apache-2.0),
  Mandarin.
- `pyannote-titanet-int8` — TitaNet-small (38.4 MB, CC-BY-4.0), English.
- `pyannote-wespeaker-int8` — WeSpeaker ResNet34-LM (25.3 MB, Apache-2.0;
  VoxCeleb weights CC-BY-4.0), English, pyannote 3.x's own embedder.

Fetch one like any model — `just android model pyannote-campplus-int8`, then
`just android push-models`; `just android probe` does not fetch it. Each bundle
also carries its tuning (`threshold`, `match`, `min_duration_on`,
`min_duration_off`); the defaults — 0.2 s and 0.4 s — apply where it omits
them, so a 0.3 s interjection is a turn, not a bridged pause. One override is
measured: WeSpeaker's `match 0.75`, its 0.5 having merged the Chinese voices.

## Settings and the RAM gate

- The switch is refused when the estimated stack — the active model plus the
  chosen engine — would exceed 75% of available memory; the refusal names both
  figures. The bundle's figure is the measured extra peak RSS below.
- **Engine** lists every bundle with its install state and a radio; choosing
  one changes the download and the RAM estimate. Each engine downloads and
  deletes on its own.
- **Speakers** caps the session book at 2–8 (default 8). Past the cap a new
  voice joins its nearest speaker instead of failing.
- **Colors**: eight slots, each defaulting to a palette checked for WCAG AA
  contrast against the current theme surface; a custom hex below 4.5:1 is
  refused, and **Reset colors** returns to the defaults.
- **Export format**: `text` (`Speaker 1: …` lines, `[overlap] …` for an
  uncertain turn) or `json` (version 2, with the sorted `speakers` and per-turn
  `start`, `end`, `speaker`, `overlap` and `text`). Both sit on the session
  clock and come from one registry, so another format is one entry.

Copy and Save diarization are disabled until at least one word carries a
label. **Stop listening** clears the transcript, so export while listening.

## Re-diarizing on demand

The Dictate menu carries **Re-diarize…** while diarization is on. It lists the
installed engines; running one reads the session's stored `audio.pcm` through
`SessionStore` and covers the whole recording, mapping through the same session
book and cap as the live pass, so a cap of two yields at most two speakers. The
RAM gate picks the form: when the recording's float copy fits a quarter of the
app's heap class and the engine plus the copy fit 75% of free memory, one pass
segments the whole recording; otherwise it is read in 30 s windows through a
fresh engine's book. Either way the runs land on the session clock through
`labelAll`; one window is held at a time, so the peak does not grow with the
session, and Stop, Close or New session drops the pass at the next window.

## Measurement

Measured on the Honor (BMH-AN10, Android 10) with the streaming int8 zipformer
resident and greedy decoding over `sample-four-voices.wav` (en, ru, zh, es; 42.5 s):

| engine | cap | diarization RTF | per-segment latency | peak RSS | bundle delta | word accuracy |
| --- | --- | --- | --- | --- | --- | --- |
| streaming only | — | — | — | 350–355 MB | — | — |
| CAM++ | 8 | 0.064 | 63–1064 ms | 508–510 MB | +153–157 MB | 84/84 (100%) |
| CAM++ | 2 | 0.065 | 63–1078 ms | 507 MB | +154 MB | 40/84 (48%) |
| ERes2Net | 8 | 0.161 | 63–2807 ms | 644 MB | +292 MB | 84/84 (100%) |
| ERes2Net | 2 | 0.162 | 63–2810 ms | 642 MB | +290 MB | 40/84 (48%) |
| TitaNet | 8 | 0.055 | 63–852 ms | 616 MB | +266 MB | 84/84 (100%) |
| TitaNet | 2 | 0.055 | 62–868 ms | 621 MB | +271 MB | 40/84 (48%) |
| WeSpeaker | 8 | 0.165 | 63–2896 ms | 521 MB | +168 MB | 84/84 (100%) |
| WeSpeaker | 2 | 0.164 | 63–2850 ms | 523 MB | +170 MB | 40/84 (48%) |
| offline: whisper-base-en + CAM++ | 8 | 0.335* | 678–1523 ms | 641 MB | +133 MB | 11/11 (100%) |

\* The offline row's RTF is the engine's decode, not the diarization pass.

**CAM++ is the recommended default**: it separates all four voices at a small
delta and is the only bilingual (en + zh) embedder. TitaNet is the fastest but
carries ~110 MB more; ERes2Net is the slowest and heaviest; WeSpeaker needs
its measured `match 0.75`. Every cap 2 run reads 40/84: four voices cannot fit
two slots, so the score shows the cap folding, not quality. The streaming-only
baseline measured 350–355 MB on repeat runs and a repeated CAM++ cap 8 run
kept its RTF identical and its delta within 4 MB. The live layer agreed with
the final labels on 31/37 voiced windows (83.8%) at cap 8 and 15/37 (40.5%)
at cap 2, at RTF 0.041; only CAM++ and ERes2Net hold up (30/37), while TitaNet
minted a fifth voice (25/37) and WeSpeaker filled all eight slots (7/37).

The catalog rounds the two cap runs (`rtf`/`memory`: CAM++ 0.06/155, ERes2Net 0.16/290, TitaNet 0.06/270, WeSpeaker 0.17/170); reproduce with:

```
just android model pyannote-campplus-int8    # host: fetch a bundle
just android samples                         # host: synthesize the fixtures
just android probe                           # build, install, push everything
just android diarize-probe                   # measure the default engine
just android diarize-probe pyannote-titanet-int8 8   # or one engine and cap
DIARIZE_FIXTURE=sample-two-voices-en-ru.wav just android diarize-probe pyannote-wespeaker-int8 8
DIARIZE_MODEL=whisper-base-en-int8 just android diarize-probe pyannote-campplus-int8 8  # offline split path
```

`just android diarize-probe [BUNDLE] [CAP…]` seeds each cap and restores the
phone's preferences on exit; BUNDLE defaults to the catalog's `default true`
engine, the fixture to `sample-four-voices.wav`, four turns over four TTS
voices. The probe scores each word's speaker against the fixture's turn table;
`DIARIZE_FIXTURE` picks another fixture (`sample-interruption.wav` puts a short
second voice between two turns); `just android live-probe [BUNDLE] [CAP]`
synthesizes a man/woman one and drives it through the live pass end to end.

### Re-diarizing a stored session

`just android rediarize-probe [MINUTES] [BUNDLE]` injects a synthetic stored
session (the fixture repeated, a word every five seconds), drives Sessions ->
open -> Listen -> Re-diarize… on the phone, and prints the form, RTF, peak RSS
and label coverage; the store it reads is in
[docs/android-sessions.md](android-sessions.md). On the Honor with CAM++:

| run | form | RTF | peak RSS delta | labels |
| --- | --- | --- | --- | --- |
| 12 min | one pass | 0.31 | +276 MB | 144/144 words, speakers 1–2 |
| 30 min | 30 s windows | 0.32 | +241 MB | 360/361 words, speakers 1–2 |

Both runs label the first and last words; the 30-minute run's extra word came
from the microphone while listening, not a gap. Both forms map through the
session book, so the cap holds; the windowed form can still split a turn at a
window edge. The pass is thermal-sensitive: after an hour of inference the same
12-minute pass measured RTF 0.97, so treat 0.30–0.32 as the cool figure.

Accuracy here is a fixture contract, not a field guarantee: clean TTS is the
easy case, and two renders of one engine do not separate at all, hence the
distinct per-language voices. The four-voice fixture tests that they stay
apart; the two-voice fixtures that one voice keeps its number across segments.
Overlapping speech: NVIDIA's multitalker parakeet int8 ran at RTF 0.97 on a
desktop for two speakers, short of the Honor, and the 6 MB streaming TSE
candidate was withdrawn. The SepFormer pass that did fit is opt-in and
measured in [android-overlap.md](android-overlap.md); far-field is unmeasured.

## Limits

- Live colours name a brand-new voice after about 2.5 s (two held windows); a
  known voice, or a match that fills the window, is coloured sooner.
- A window spanning a turn boundary embeds a mix, so rapid turns can take a
  wrong provisional colour until the accurate pass corrects it.
- The live layer costs RTF 0.041 while listening; switch it off for the offline-only cost.
- A later window can recolor words already read; the 20 s window limits that.
- The whole-session pass reads the recording as it was when it started, so
  audio the microphone appends during the pass keeps its live labels.
- An engine is 28–42 MB on disk, adds 125–290 MB resident, and costs 0.06–0.17x live; hence opt-in.
- A short second voice between two turns can fold into the first: the 1.1 s
  `sample-interruption.wav` interjection measured one local speaker everywhere.
- A decoder without token times decodes only the diarizer's runs, so speech
  under `min_duration_on` is never transcribed, unlike the token-time path.
- `OfflineSpeakerDiarization` has no overlap label of its own: concurrent runs
  are marked overlap/uncertain or resolved by separation ([android-overlap.md](android-overlap.md)).
- The book's match threshold is fixture-tuned (0.5 CAM++/ERes2Net/TitaNet, 0.75 WeSpeaker); field tuning is open.
