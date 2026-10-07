# Android diarization

[android/README.md](../android/README.md) covers the app; this page is the
opt-in diarization mode's design, models, costs and measurement.

## What it does

With **Settings -> Diarization** on, every finalized segment is diarized after
its words are typed: the Dictate transcript colors each word by its speaker,
and the overflow menu gains **Copy diarization**, **Save diarization** and
**Re-diarize…**. The mode is off by default, costs the chosen engine's 28–42 MB
download and a measured 185–350 MB of extra resident memory (the bundle deltas
below), and changes nothing when off — no colors, no menu items, no bundle
loaded. With **Live colours** on (the default), the words still being
recognized get a provisional colour within about two seconds; off, they stay
uncoloured until the segment ends.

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

Live colours run a second, cheaper layer: every second the last 1.5 s of
speech is embedded through the same session book and published as a provisional
run. A window counts as speech only after the RMS floor and the bundle's Silero
VAD, so room tone and a quiet trailing breath never reach the extractor. Any
new voice, the first included, is held for two matching windows; a match to a
known speaker is named at once. The run colours the in-progress words and rides
into the segment, where the accurate pass overwrites it. The layer shares the
single worker and its guards, so Clear and Undo drop it too.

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
`min_duration_off`); the defaults apply where it omits them, and one override
is measured — WeSpeaker's `match 0.75`, its 0.5 having merged the Chinese voices.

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
- **Export format**: `text` (`Speaker 1: …` lines) or `json`, with the sorted
  `speakers` and per-turn `start`, `end`, `speaker` and `text`. Both sit on the
  session clock and come from one registry, so another format is one entry.

Copy and Save diarization are disabled until at least one word carries a
label. **Stop listening** clears the transcript, so export while listening.

## Re-diarizing on demand

The Dictate menu carries **Re-diarize…** while diarization is on. It lists the
installed engines; running one reads the session's stored `audio.pcm` through
`SessionStore` and covers the whole recording. It maps through the same session
book and cap as the live pass, so a re-diarization colours speakers the way
dictation did — a cap of two yields at most two speakers. The RAM gate only
picks the form: when the recording's float copy fits a quarter of the app's
heap class and the engine plus the copy fit 75% of free memory, one pass
segments the whole recording; otherwise it is read in 30 s windows through a
fresh engine's book. Either way the runs land on the session clock and are
applied through `labelAll`; one window is held at a time, so the peak does not
grow with the session, the screen shows a measured fill, and Stop, Close or New
session drops the pass at the next window.

## Measurement

Measured on the Honor (BMH-AN10, Android 10) with the streaming int8 zipformer
resident, greedy decoding and no second pass, over the synthetic four-voice
fixture (`sample-four-voices.wav`: English, Russian, Chinese, Spanish, one turn
per voice, 42.5 s):

| engine | cap | diarization RTF | per-segment latency | peak RSS | bundle delta | word accuracy |
| --- | --- | --- | --- | --- | --- | --- |
| streaming only | — | — | — | 350 MB | — | — |
| CAM++ | 8 | 0.077 | 63–1072 ms | 533 MB | +184 MB | 85/85 (100%) |
| CAM++ | 2 | 0.077 | 62–1088 ms | 534 MB | +185 MB | 40/85 (47%) |
| ERes2Net | 8 | 0.197 | 62–2846 ms | 707 MB | +357 MB | 85/85 (100%) |
| ERes2Net | 2 | 0.199 | 63–2883 ms | 697 MB | +347 MB | 40/85 (47%) |
| TitaNet | 8 | 0.065 | 63–883 ms | 671 MB | +320 MB | 85/85 (100%) |
| TitaNet | 2 | 0.064 | 63–883 ms | 677 MB | +326 MB | 40/85 (47%) |
| WeSpeaker | 8 | 0.201 | 64–2912 ms | 561 MB | +210 MB | 85/85 (100%) |
| WeSpeaker | 2 | 0.201 | 62–2914 ms | 560 MB | +209 MB | 40/85 (47%) |

**CAM++ is the recommended default**: it separates all four voices at the
smallest delta and is the only bilingual (en + zh) embedder. TitaNet is the
fastest but carries ~135 MB more; ERes2Net is the slowest and heaviest;
WeSpeaker needs its measured `match 0.75` (at the 0.5 default the Chinese and
Spanish voices merged into the English one, 40/85). Every cap 2 run reads 40/85:
four voices cannot fit two slots, so the score shows the cap folding, not
quality. The streaming-only baseline measured 348–351 MB on repeat runs (a
first run after an install can read ~285 MB) and repeated CAM++ runs kept the
delta within ±3 MB. The live layer over the same fixture agreed with the final
labels on 33/37 voiced windows (89%) at cap 8 and 16/37 (43%) at cap 2, at
RTF 0.035; a man/woman live-probe run scored 57/62 words (91.9%).

The catalog rounds the two cap runs (`rtf`/`memory`: CAM++ 0.08/185, ERes2Net 0.20/350, TitaNet 0.06/325, WeSpeaker 0.20/210); reproduce with:

```
just android model pyannote-campplus-int8    # host: fetch a bundle
just android samples                         # host: synthesize the fixtures
just android probe                           # build, install, push everything
just android diarize-probe                   # measure the default engine
just android diarize-probe pyannote-titanet-int8 8   # or one engine and cap
DIARIZE_FIXTURE=sample-two-voices-en-ru.wav just android diarize-probe pyannote-wespeaker-int8 8
```

`just android diarize-probe [BUNDLE] [CAP…]` seeds each cap and restores the
phone's preferences on exit; BUNDLE defaults to the catalog's `default true`
engine, the fixture to `sample-four-voices.wav` — four turns over four TTS
voices (English aiden, Russian ryan, Chinese vivian, Spanish serena) with a
`.turns` table. The probe pairs each logged word with the turn its time falls
in and scores the best mapping of observed ids to the fixture's;
`DIARIZE_FIXTURE` picks another fixture; `just android live-probe [BUNDLE] [CAP]`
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

Both runs label the first and last words; the 30-minute run's extra word is one
the live recognizer added from the microphone while listening, not a gap. Both
forms map through the session book, so the cap holds; the windowed form can
still split a turn at a window edge. The pass is thermal-sensitive: after an
hour of inference the same 12-minute pass measured RTF 0.97, so treat 0.30–0.32
as the cool-device figure.

Accuracy here is a fixture contract, not a field guarantee: clean TTS is the
easy case, and two renders of one engine do not separate at all, hence the
distinct per-language voices. The four-voice fixture tests that they stay
apart; the two-voice fixtures that one voice keeps its number across segments.
Overlapping speech was measured in October 2026 and stays unseparated:
NVIDIA's multitalker parakeet int8 (parakeet-rs plus Nemotron-3 diarization)
ran at RTF 0.97 on a desktop with four threads for two speakers and 1.34 GB
peak RSS, several times short of the Honor, and the 6 MB streaming TSE
candidate was withdrawn by its author — so two people talking at once still
take one speaker's color. A second measurement the same month found an
offline separator that works: SepFormer-WHAMR int8 (Apache-2.0, 30 MB)
scores +10.4 dB average SI-SNRi on the same fixture with each stream ~29 dB
down on the other source, but at RTF ~2 on the Honor it is a future opt-in
pass on short overlap patches, not wired in. Far-field audio is still
unmeasured.

## Limits

- Live colours name a brand-new voice after about 2.5 s (two held windows); a
  known voice, or a match that fills the window, is coloured sooner.
- A window spanning a turn boundary embeds a mix, so rapid turns can take a
  wrong provisional colour until the accurate pass corrects it.
- The live layer costs the measured RTF 0.035 while listening; switch it off
  to restore the offline-only cost.
- A later window can recolor words already read; the twenty-second window
  keeps that to the last utterances.
- The whole-session pass reads the recording as it was when it started, so
  audio the microphone appends during the pass keeps its live labels.
- An engine is 28–42 MB on disk and adds 185–350 MB resident; segmentation
  costs 0.06–0.20x live (0.31–0.32x for a stored-session pass), hence opt-in.
- `OfflineSpeakerDiarization` reports no overlap labels; two people talking at
  once are attributed to one of them.
- The book's match threshold is fixture-tuned (0.5 CAM++/ERes2Net/TitaNet, 0.75 WeSpeaker); field tuning is open.
