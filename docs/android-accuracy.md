# Android accuracy A/B

[android/README.md](../android/README.md) covers using the app; this page is
the maintainer's accuracy comparison. The bundled int8 model is weak on
non-native, accented English; the fp32 encoder (`zipformer-en-fp32`) is the
higher-accuracy option. A generated TTS clip is not an accent, so the accented
comparison is a maintainer step and the audio never leaves the device:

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
— and the process peak RSS; a WAV probe run stores its streaming and offline
models the same way, the streaming number taken from the feed spans alone so
the offline passes in the same run cannot inflate it. The Models row shows each
source on its own line, `measured here` and `WAV probe`, with a
`~ N s per 10 s of speech` pace, and falls back to the catalog's as
`catalog reference` until the model has run. The live number runs 2–3× the
probe's, because a real session paces at audio rate and shares the CPU while
the probe feeds the model as fast as it consumes it. The entries live as
`measured_rtf_<id>` / `measured_rss_<id>` (live) and `probe_rtf_<id>` /
`probe_rss_<id>` (probe) in the app's `blustroke.xml`; the first run is stored
alone and later ones blend a quarter at a time, so one busy session cannot
swing the row.

## Decoding: greedy vs beam

Settings -> **Decoding** is a global choice, default **Greedy (fast)**.
**Beam (more accurate)** sets `modified_beam_search` with `maxActivePaths = 4`
on a streaming transducer; it is refused for T-one CTC, which says so in the
card. A live session rebuilds on a change and keeps the on-screen transcript.
The WAV probe takes a one-run override, keeping the second pass out of the
measurement with `twopass none`:

```
adb shell am start -n com.blustroke.app/.MainActivity \
  --ez autorun true --es decoding beam --es twopass none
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
nothing about decoding. Only a transducer can be biased: with T-one (CTC) or a
2-pass model active the card names the model, the list is ignored and
`BlustrokeService` logs `hotwords: <id> cannot use them; ignoring <n>`. The
phrases are never logged, only their count.

The WAV probe takes a one-run override, so the store needs no edit for a
measurement (`none` is the empty list):

```
adb shell am start -n com.blustroke.app/.MainActivity \
  --ez autorun true --es hotwords BLUSTROKE --es twopass none
```

Several phrases are `;`-separated inside one argument, so quote the whole
command for the device shell:

```
adb shell "am start -n com.blustroke.app/.MainActivity \
  --ez autorun true --es hotwords 'BLUSTROKE;KUBERNETES' --es twopass none"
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

## Second pass (2-pass mode)

The 2-pass mode re-recognizes each finalized segment with an offline model on a
separate worker and rewrites the already-typed draft through the dongle's
snapshot diff. It is a global setting on the Models screen, off by default; a
rewrite that
arrives after the next utterance's first partial is typed is dropped, and a
segment that fired a text command is never re-recognized (its spoken trigger
would come back).

1. Fetch the offline models, then install and push as usual:
   `just android model moonshine-base-en-v2` (English, 135 MB, MIT),
   `just android model sensevoice-zh-en-int8` (Chinese + English, 228 MB),
   `just android model whisper-small-multi-int8` (English + Russian + Chinese,
   358 MB, MIT), `just android model whisper-base-multi-int8` (same coverage,
   153 MB, MIT) and/or `just android model whisper-base-en-int8` (focused
   English, 153 MB, MIT), `just android install`, `just android push-models`.
2. On the Models screen, tap the radio of an offline entry under the
   **2-pass** header (only entries covering the languages in use can be
   turned on; tapping the picked radio again turns the pass off).
   A live session restarts; `BlustrokeService` logs `2pass <id> enabled` and
   `second pass <id> ready in …ms`. A multilingual Whisper entry also gets the
   active device's first language as its `language` hint; a focused entry
   keeps its pin.
3. Compare without touching the setting with the `twopass` extra, which
   overrides the pick for one WAV probe run:
   `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es twopass moonshine-base-en-v2`.
   The log prints the streaming metric line (`audio … RTF … | <draft>`), one
   `segment <n>: <start>s..<end>s, <m> word(s)` line per endpoint, and then
   `2pass <id>: wall … RTF(offline) … peakRSS … | <revised text>`.
   On a `ru`-first device the probe takes `sample-ru.wav`, so
   `--es twopass whisper-base-multi-int8` measures the Russian pass with the
   hint set to `ru`.
4. For the accented A/B, push the accented clip over `sample.wav` as in the
   first procedure, run the probe with the setting Off and On, and compare the
   words; the mode's costs are the model download, its resident memory (on the
   P30 Pro, with the streaming int8 zipformer resident, Moonshine base peaked
   at ~655 MB and SenseVoice at ~624 MB; on the Honor, Whisper base.en peaked
   at ~631 MB over `sample.wav`, Whisper base multilingual at ~806 MB and
   Whisper small at ~1435 MB over `sample-ru.wav` with T-one resident) and the
   rewrite delay (offline decode time on each segment: ~0.5 s for the 7.5 s
   synthetic clip at RTF ~0.07; Whisper small ran at RTF ~1.19 on the Russian
   sample, so its rewrite can land after the next utterance and be dropped).
   The draft still appears live, so only the correction is late. Whisper pads
   every segment to 30 s, so its decode floor is fixed and it can hallucinate
   on silence or very short audio; prefer Moonshine when that matters.
5. Remove the clip from the device when done and re-push the generated sample
   with `just android push-models`.
