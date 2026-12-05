# Android STT models: the 2026 landscape

[android/README.md](../android/README.md) covers using the app and
[android-accuracy.md](android-accuracy.md) the maintainer's A/B. This page is
the landscape behind the catalog: what the pinned engine can already run, what
each 2026 candidate costs, and what is deliberately not shipped.

Sizes are the sum of the files the app downloads, which is what the picker
shows; the release tarball is about a third smaller. WER is the model card's
published figure on its own test set, so it ranks candidates within a family,
never across them. Nothing here is measured on the Honor unless it says so.

## The engine is not the constraint

The app pins sherpa-onnx v2.0.3. Its vendored Kotlin API is byte-identical to
upstream at that tag, and both the API and the native library already expose
every offline family the 2026 models need: `canary`, `cohere-transcribe`,
`omnilingual`, `funasr-nano`, `medasr`, `zipformer-ctc`, `wenet-ctc`,
`nemo-ctc`, `qwen3-asr`, `moonshine` v2, plus the streaming transducer that
Nemotron uses. `ModelFamily` in `ModelCatalog.kt` is the only gate: a new
family is one enum value, its `streaming` and `canBeam` arms, a `parse` token,
an `offlineModelConfig` arm, the offline error arm of
`SherpaSession.modelConfig`, and a catalog entry.

| Family | In v2.0.3 | In the app | First entry |
| --- | --- | --- | --- |
| transducer, streaming | yes | `TRANSDUCER` | zipformer-en-int8 |
| tone-ctc, streaming | yes | `TONE_CTC` | t-one-ru |
| whisper | yes | `WHISPER` | whisper-small-multi-int8 |
| moonshine, v1 and v2 | yes | `MOONSHINE` | moonshine-base-en-v2 |
| sense-voice | yes | `SENSE_VOICE` | sensevoice-zh-en-int8 |
| qwen3-asr | yes | `QWEN3_ASR` | qwen3-asr-0.6b |
| nemo-transducer, offline | yes | `NEMO_TRANSDUCER` | gigaam-v4-ru-en |
| nemo-ctc | yes | — | GigaAM v2 |
| canary | yes | — | Canary 180M flash |
| omnilingual | yes | — | Omnilingual 300M |
| cohere-transcribe | yes | — | Cohere Transcribe |
| funasr-nano | yes | — | Fun-ASR Nano |

A NeMo transducer needs no new catalog key. The package's ONNX metadata
carries `model_type=EncDecRNNTBPEModel`, which `OfflineRecognizerImpl::Create`
dispatches to the NeMo transducer impl, and GigaAM's `is_giga_am=1` makes that
impl override the feature config to 64 mel bins, `low_freq 0`, `high_freq
8000`, `hann` and no pre-emphasis — so the app's hardcoded 80 is replaced
before the first stream is created. The family arm sets `modelType =
"nemo_transducer"` anyway: without it the recognizer warns `Invalid
model_type` and loads the model once to read the type. The only new code is
the family arm.

## Candidates

Ordered by what they buy the app. `en ru de fr es` are the five layouts the
dongle already carries, so a model covering them is worth more than one that
does not. The landing order is the tasks', not this table's: GigaAM first
because it is the one that gets used, then the bump, Parakeet, the beam
change, Rumble, Nemotron, Canary and Omnilingual.

| Model | Family | Download | Languages | License | Published WER | Verdict |
| --- | --- | --- | --- | --- | --- | --- |
| Nemotron 3.5 ASR Streaming 0.6B | transducer | 651 MB | 40 locales, incl. all five | OpenMDW-1.1 | FLEURS at 1.12 s: en 7.91, es 4.11, de 8.31, fr 9.03, ru 9.17 | the live upgrade; measure RTF first |
| Parakeet TDT 0.6B v3 | nemo-transducer | 640 MB | 25 European, incl. all five | CC-BY-4.0 | FLEURS en 4.85, de 5.04, fr 5.15, es 3.45, ru 5.51 | the accuracy flagship |
| Rumble-2-Flash | qwen3-asr | 628 MB | 45, incl. all five | Apache-2.0 | OALB en 6.60, de 5.52, es 3.73, fr 7.21 | catalog-only; best value |
| Canary 180M flash | canary | 198 MB | en de fr es | CC-BY-4.0 | CV16.1 en 6.99, de 4.03, es 3.31, fr 5.88 | the cheap multilingual |
| Omnilingual 300M CTC v2 | omnilingual | 348 MB | 1600+ | Apache-2.0 | — | the coverage moonshot |
| GigaAM v4 ru-en | nemo-transducer | 236 MB | ru en | MIT | Golos Crowd 4.56, Golos Farfield 3.62 (v3 RNN-T 7.43 / 4.97) | the Russian upgrade |
| SenseVoice 2025-09-09 | sense-voice | 226 MB | zh en ja ko yue | FunASR | — | same-family refresh |
| Cohere Transcribe | cohere-transcribe | 2.7 GB | 14 | Apache-2.0 | OALB en 5.42 | too heavy for the Honor |
| Kroko en | transducer | 68 MB | en de fr es | CC-BY-SA | — | share-alike, no published WER |

`Rumble-2-Flash` is the cheapest win: it is a Qwen3-ASR export with the same
`conv_frontend` / `encoder` / `decoder` / `tokenizer` layout the app already
builds, so it is a catalog entry and nothing else. `Nemotron 3.5` is the
biggest UX change — one streaming model with live partials in five languages —
but a 0.6B encoder on this phone may not hold real time, and the app's live
path paces at audio rate, so it must be measured before it is offered.

## What the phone can take

The Honor's measured peaks bracket the new candidates: SenseVoice (234M CTC)
0.06 RTF / 624 MB, Whisper small (244M encoder-decoder) 1.19 / 1435 MB,
Qwen3-ASR 0.6B (LLM decoder) 0.59 / 1912 MB. A 600M FastConformer encoder with
a small TDT or RNNT decoder should land between SenseVoice and Qwen3-ASR —
roughly 0.2–0.4 RTF and 800–1100 MB — which is a hypothesis, not a number.
The 198–348 MB entries are the low-risk half: none is a bigger download than
the Whisper small entry the app already ships. The 628–651 MB entries are the
same size class as Qwen3-ASR 0.6B, which the phone already runs at 0.59 RTF.

## GigaAM v4, measured on the emulator

The x86_64 AVD runs the same APK and the same native engine, so it settles
transcript quality without the phone. It cannot settle RTF or RSS: those stay
unmeasured until the Honor runs the entry. On `sample-ru.wav` (8.00 s):

| Model | Transcript |
| --- | --- |
| GigaAM v4 | Быстрая коричневая лиса прыгает через ленивую собаку. Bluestroke распознает речь на телефоне и печатает её на компьютере. |
| t-one-ru | Быстрая коричневая леса прыгает через ленивую собаку блюстрог распознает речь на телефоне и печатает ее на компьютере |

GigaAM gets the word (`лиса`, not `леса`), the brand (`Bluestroke`, not
`блюстрог`), the `ё`, and the sentence punctuation and capital; T-one gets none
of those. On `sample.wav` GigaAM drops the opening "The quick" and spells the
brand `Bluestroke`, so English is usable but weaker than Russian.

The emulator's numbers rank nothing: 0.12 decode RTF and 479 MB peak RSS for
GigaAM against 0.085 and 625 MB for T-one. The phone's are the ones that count.

## Parakeet TDT 0.6B v3, measured on the emulator

The accuracy flagship transcribes all five layouts on the x86_64 AVD at
0.21–0.27 decode RTF and 919–943 MB peak RSS, the heaviest entry the app
carries. The brand is mangled in every language (`Blusstroke`, `Blue stroke`,
`Louis stroke`, `Blastroke`, `Блюстроук`): the fixtures are synthetic TTS, which
is out of domain. German loses the casing and punctuation on the second
sentence, and French hallucinates `la table` where the fixture says `le tape`.
Russian is weaker than GigaAM — `Быстрые коричневые леса` against GigaAM's
`Быстрая коричневая лиса` — so GigaAM stays the Russian pick.

## Beam on an offline transducer, measured on the emulator

`nemo-transducer` honors the Settings choice now. On the x86_64 AVD:

| Entry | Greedy RTF | Beam RTF | Transcript change |
| --- | --- | --- | --- |
| gigaam-v4-ru-en | 0.117 | 0.153 | none |
| parakeet-tdt-0-6b-v3 | 0.226 | 0.326 | `Blusstroke` → `Blustroke` |

Beam costs 30–44% more decode time. It fixed one word on Parakeet and nothing
on GigaAM, so greedy stays the default and beam is the lever a user pulls when
a word matters.

## Ruled out

- **Cohere Transcribe.** 2B parameters and a 2.7 GB download for 14 languages;
  the Honor already struggles with Whisper small at 1.19 RTF.
- **Kroko.** CC-BY-SA community weights and no published WER; the small
  download is attractive but the license and the evidence are not.
- **ZIPA.** Phone recognition, not text.
- **MedASR, TeleSpeech, FireRedASR2.** Single-domain or Chinese-only; no
  layout the dongle carries needs them.
- **Whisper turbo and distil-large.** 800 MB and up, and the family is already
  the slowest per second of audio on this phone.

## The v2.0.3 bump

The app pins v2.0.3 (2026-11-22), up from v1.13.8. The Android tarball has the
same shape, but the Kotlin API diff is larger than the release notes suggest:
seven new files (the forced aligner, its config, options and result, two
alignment types, and the diacritizer), a `words` field on the result,
`ctcFstDecoderConfig`, `qnnConfig` on three more configs, `htpPerfMode` on
`QnnConfig`, VoxLock on the denoiser, a `lang()` accessor and pre-phonemized
input on TTS, and `SpeechSegment.start` widening from `Int` to `Long`. It buys
the fixes the new families need: the moonshine v2 attention mask, byte-level-BPE
character loss in the Cohere recognizer, `modified_beam_search` dropping speech
for NeMo TDT (the offline path does not read the beam choice yet, so that fix
needs its own change), hotwords for streaming NeMo transducers, and NeMo's
additive log-zero mel guard.

### Re-measured on the emulator

The bump is behavior-neutral on every entry the app ships. On the x86_64 AVD,
with the same fixtures:

| Entry | Transcript | RTF (decode) | Peak RSS |
| --- | --- | --- | --- |
| zipformer-en-int8 | The quick brown fox jumps over the lazy dog blush stroke measures speech recognition on the phone and types it on the computer | 0.119 | 313 MB |
| moonshine-base-en-v2 | Brown fox jumps over the lazy dog. Blustroke measures speech recognition on the phone and types it on the computer. | 0.076 | 469 MB |
| gigaam-v4-ru-en | Быстрая коричневая лиса прыгает через ленивую собаку. Bluestroke распознает речь на телефоне и печатает её на компьютере. | 0.262 | 474 MB |
| t-one-ru | Быстрая коричневая леса прыгает через ленивую собаку блюстрог распознает речь на телефоне и печатает ее на компьютере | 0.100 | 624 MB |

GigaAM and T-one return the same transcripts as on v1.13.8. The offline path
still drops the opening "The quick" on `sample.wav` while the streaming
zipformer keeps it, so that is the segmenter's first window, not the engine.

## Measuring

`just android model <id>`, `just android install` and `just android
push-models` put an entry on the phone; `just android probe` is the same three
for the default entry plus the fixtures, and needs the TTS server only when a
fixture is missing. Activate the entry in the picker and run the WAV probe —
**Run WAV probe** in the app, or `adb shell am start -n
com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample-ru.wav` —
and the run stores `probe_rtf_<id>` and `probe_rss_<id>`, which the Models row
shows as `WAV probe`. A streaming entry also needs a live session, because the
probe feeds as fast as the model consumes and the live number runs 2–3× the
probe's; that one stores `measured_rtf_<id>` and `measured_rss_<id>`. The
fixtures already cover en, ru, de, fr, es and the code-switched zh-en clip;
`just android samples` regenerates them. A candidate that cannot hold RTF below
~0.7 live is not a live model on this phone, whatever its WER.

The language hint a probe or a live session passes is the active device's first
language, derived from its layout cycle — not the fixture's. A model that takes
a hint (Whisper, Canary, Nemotron) decodes every fixture in that language
unless the device's first layout matches it, so put the fixture's layout first
on the device before each run.
