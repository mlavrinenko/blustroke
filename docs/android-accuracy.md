# Android accuracy A/B

[android/README.md](../android/README.md) covers using the app; this page is
the maintainer's accuracy comparison. The bundled int8 model is weak on
non-native, accented English; the fp32 encoder (`zipformer-en-fp32`) is the
higher-accuracy option. The candidates that would replace it, with their
published WER and what each costs the app, are in
[android-models.md](android-models.md). A generated TTS clip is not an accent,
so the accented comparison is a maintainer step and the audio never leaves the
device:

1. Fetch and install both models: `just android models`,
   `just android model zipformer-en-fp32`, `just android install`,
   `just android push-models` (or download fp32 from the in-app picker).
2. Push one accented clip over the existing WAV path, never into the repo:
   `adb push /tmp/accented.wav /sdcard/Android/data/com.blustroke.app/files/sample.wav`
   (16 kHz mono PCM; it overwrites `sample.wav`; the probe resamples linearly).
3. Activate the int8 entry in the picker, run **Run WAV probe** (or
   `--ez autorun true`), and record the transcript and the `BlustrokeProbe`
   metric line.
4. Activate `zipformer-en-fp32`, repeat, and compare the words. For reference,
   the Honor's synthetic sample measured int8 RTF 0.09 / 253 MB peak RSS and
   fp32 RTF 0.14 / 548 MB.
5. Remove the clip from the device when done and re-push the generated sample
   with `just android push-models`.

The same swap-and-run path measured the multilingual entries: generate the
language clip, push it under its own name
(`adb push android/models/sample-ru.wav /sdcard/Android/data/com.blustroke.app/files/`),
give the active device a layout for that language and run the WAV probe —
the probe takes `sample-<tag>.wav` when it exists, so there is no rename. T-one (Russian,
streaming CTC) measured RTF ~0.18 and ~628 MB peak on its 6.36 s reference
clip; the bilingual zh-en zipformer measured RTF ~0.46 and ~442 MB on the
code-switched `sample-zh-en.wav`, transcribing its Chinese/English mix.
`SherpaSession.finish()` feeds a bounded one-second silence pad before
flushing, so the model's right context drains and the last words survive: the
T-one reference recovered its `давай я жду` tail and the bilingual clip its
closing `句子`, for a measured added Stop cost of ~0.1 s (bilingual) to ~0.2 s
(T-one) of wall time over the same clip without the pad.

## Measured on this phone

A live session stores the active model's own RTF — the recognizer's feed spans
over the audio seconds, not the ~1.0 wall/audio the live status sheet paces at
— and the process peak RSS; a WAV probe run stores the engine it ran the same
way, the streaming number from the feed spans and the offline one from its
decodes. The Models row shows each
source on its own line, `measured here` and `WAV probe`, with a
`~ N s per 10 s of speech` pace, and falls back to the catalog's as
`catalog reference` until the model has run. The live number runs 2–3× the
probe's, because a real session paces at audio rate and shares the CPU while
the probe feeds the model as fast as it consumes it. The entries live as
`measured_rtf_<id>` / `measured_rss_<id>` (live) and `probe_rtf_<id>` /
`probe_rss_<id>` (probe) in the app's `blustroke.xml`; the first run is stored
alone and later ones blend a quarter at a time, so one busy session cannot
swing the row.

## Offline engines

Any installed catalog entry can be the engine. An offline family (Whisper,
Moonshine, SenseVoice, Qwen3-ASR) has no partials: the mic is cut into speech windows by
the `silero_vad.onnx` the catalog pins beside the entry (the cap-only fallback
when it is absent), windows decode one at a time on a worker, and each is typed
the moment its decode returns — the text trails the speech, and the Dictate
pill shows the backlog in seconds until it drains. The window's link state is
fixed where its audio began, so a link that returns mid-window cannot retype a
phrase that began down.

The WAV probe runs the same engine, at real-time cadence, and stores the
decode's own RTF as the model's `probe_rtf_<id>`. Measured on the Honor
(BMH-AN10), decode-only RTF and peak RSS:

| Model | Clip | RTF | Peak RSS |
| --- | --- | --- | --- |
| whisper-base-en-int8 | 7.52 s en | 0.30 | ~497 MB |
| whisper-small-multi-int8 | 8.00 s ru | 1.21 | ~958 MB |

Whisper base.en keeps up with speech; Whisper small is slower than real time on
this phone, so a continuous session builds a backlog (4.1 s here) and the text
lands behind the speaker — the intended trade for its Russian quality.

## Decoding: greedy vs beam

Settings -> **Decoding** is a global choice, default **Greedy (fast)**.
**Beam (more accurate)** sets `modified_beam_search` with `maxActivePaths = 4`
on a streaming transducer; it is refused for T-one CTC, which says so in the
card. A live session rebuilds on a change and keeps the on-screen transcript.
The WAV probe takes a one-run override:

```
adb shell am start -n com.blustroke.app/.MainActivity \
  --ez autorun true --es decoding beam
```

On the Honor (BMH-AN10) with the shipped int8 English zipformer and its 7.52 s
synthetic sample, two runs each:

| Mode | Wall | RTF | Peak RSS |
| --- | --- | --- | --- |
| Greedy | 0.81 s | 0.107–0.108 | 276–281 MB |
| Beam | 0.86 s | 0.114 | 277–282 MB |

Both modes transcribed the sample identically: "The quick brown fox jumps over
the lazy dog blush stroke measures speech recognition on the phone and types it
on the computer". Beam cost ~1.06x wall time here, not the ~1.3x upstream
reports, and peak RSS stayed flat because the resident model dominates and the
beam allocates a few paths rather than a second copy. Issue #845's beam-only
words did not reproduce, and with no measured accuracy win the default stays
greedy; beam is the opt-in lever for accented speech, where the A/B procedure
above (push a clip over `sample.wav`) applies the same way.

## Hotwords (contextual biasing)

Settings -> **Hotwords** keeps one phrase list per device, empty by default.
The live session builds its stream with the list, so a name the model tends to
mishear is recognized as written; a phrase may carry sherpa's per-phrase boost
as a trailing `:2.0`. The catalog entry names the model's tokenizer: sherpa's
modeling unit and, for a bpe-style unit, a `bpe.vocab` committed under
`assets/hotwords/` and exported from the model's own `bpe.model` (the engine
reads the vocab text, not the binary model); a `cjkchar` model needs no vocab
and carries the unit alone. Adding a model with hotwords is one catalog line
plus `just android hotwords-vocab`, which re-exports every asset from the
pinned models. Phrases are uppercased before encoding because that BPE is
trained on uppercase text; the transcript is sentence-cased as usual, so a
mid-sentence phrase prints lowercase.

A non-empty list forces `modified_beam_search` for the session, even when
Settings -> Decoding says Greedy, and the card says so. An empty list changes
nothing about decoding. Only a transducer can be biased: with T-one (CTC)
active the card names the model, the list is ignored and `BlustrokeService`
logs `hotwords: <id> cannot use them; ignoring <n>`. The phrases are never
logged, only their count.

The WAV probe takes a one-run override, so the store needs no edit for a
measurement (`none` is the empty list):

```
adb shell am start -n com.blustroke.app/.MainActivity \
  --ez autorun true --es hotwords BLUSTROKE
```

Several phrases are `;`-separated inside one argument, so quote the whole
command for the device shell:

```
adb shell "am start -n com.blustroke.app/.MainActivity \
  --ez autorun true --es hotwords 'BLUSTROKE;KUBERNETES'"
```

On the Honor (BMH-AN10) with the shipped int8 English zipformer and its 7.52 s
synthetic sample:

| List | Method | Wall | RTF | Peak RSS |
| --- | --- | --- | --- | --- |
| none | beam | 0.87 s | 0.116 | 276–285 MB |
| `BLUSTROKE` | beam (forced) | 0.87 s | 0.116 | 278–280 MB |
| `BLUSTROKE`, setting Greedy | beam (forced) | 0.87 s | 0.116 | 280 MB |

The baseline transcribes the brand as "blush stroke"; the one hotword joins and
corrects it to "blustroke", and removing the list restores the baseline exactly.
Sherpa's default score 1.5 was enough, so no `:score` tuning was needed for this
phrase; a rare term that still slips through is the case to raise it, one
phrase at a time. The real test is the maintainer's own names over the accented
clip procedure above.
