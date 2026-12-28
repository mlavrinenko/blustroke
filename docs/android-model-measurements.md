# Android model measurements

What each catalog entry actually did on the x86_64 AVD, and what that settles.
The landscape, the candidates and the catalog rules live in
[android-models.md](android-models.md); this page is the evidence.

The AVD runs the same APK and the same native engine, so it settles transcript
quality without the phone. It cannot settle RTF or RSS: those stay unmeasured
until the Honor runs the entry, and the catalog's `rtf` and `memory` keys stay
unset until then.

## GigaAM v4

On `sample-ru.wav` (8.00 s):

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

## Parakeet TDT 0.6B v3

The accuracy flagship transcribes all five layouts on the x86_64 AVD at
0.21–0.27 decode RTF and 919–943 MB peak RSS, the heaviest entry the app
carries. The brand is mangled in every language (`Blusstroke`, `Blue stroke`,
`Louis stroke`, `Blastroke`, `Блюстроук`): the fixtures are synthetic TTS, which
is out of domain. German loses the casing and punctuation on the second
sentence, and French hallucinates `la table` where the fixture says `le tape`.
Russian is weaker than GigaAM — `Быстрые коричневые леса` against GigaAM's
`Быстрая коричневая лиса` — so GigaAM stays the Russian pick.

## Beam on an offline transducer

`nemo-transducer` honors the Settings choice now. On the x86_64 AVD:

| Entry | Greedy RTF | Beam RTF | Transcript change |
| --- | --- | --- | --- |
| gigaam-v4-ru-en | 0.117 | 0.153 | none |
| parakeet-tdt-0-6b-v3 | 0.226 | 0.326 | `Blusstroke` → `Blustroke` |

Beam costs 30–44% more decode time. It fixed one word on Parakeet and nothing
on GigaAM, so greedy stays the default and beam is the lever a user pulls when
a word matters.

## Rumble-2-Flash

Rumble is 29% faster and 30% lighter than Qwen3-ASR 0.6B, spells the brand
right in English, and keeps `речь на телефоне` where Qwen3-ASR hears `речной
телефон`. It emits a `Language <name>.` prefix the app does not strip — twice
on French, and Spanish ends on `Language none,`. That prefix is the price.

| Entry | RTF | Peak RSS | English | Russian |
| --- | --- | --- | --- | --- |
| rumble-2-flash | 0.665 | 1035 MB | Language english. The quick brown fox… Bluestroke… | Language russian. Быстрые коричневые лиса… речь на телефоне… |
| qwen3-asr-0.6b | 0.930 | 1470 MB | The quick brown fox… Blustroke… | Быстрая коричневая лиса… речной телефон… |

## Nemotron 3.5 ASR Streaming

The first streaming entry that is not English, and the first to take a language
hint. On the x86_64 AVD, greedy, with the device's first layout set to the
fixture's language:

| Fixture | Hint | RTF | Peak RSS | Transcript |
| --- | --- | --- | --- | --- |
| sample.wav | en | 0.757 | 1054 MB | Quick brown fox jumps over the lazy dog.  Blustroke measures speech recognition on the phone and types it on the computer |
| sample-ru.wav | ru | 0.641 | 1025 MB | Быстрое коричневое леса прыгает через леневую собаку.  Блюстроук распознает речь на телефоне и печатает ее на компьютере |

Beam costs more: 0.774 English and 0.993 Russian, the latter at the edge of
real time. The hint reaches the stream — the log names it — and a Russian
device decoding an English fixture returns mixed-script garbage, which is the
hint working, not a bug. The model drops the opening "The" on `sample.wav`
where the zipformer keeps it, and its Russian is weaker than GigaAM's.

The live RTF is unmeasured: the AVD has no microphone, so the probe's decode
RTF is the bound. 0.64–0.83 holds real time, but only 1.2–1.6×, and the Honor
is the phone that decides whether the entry stays.

## Canary 180M flash

The cheapest multilingual entry: 198 MB, 0.30–0.61 decode RTF and 629–673 MB
peak RSS, the lightest of the four. It is also the weakest on the brand — every
fixture mangles it — and it emits stray ` . ` tokens. On the four fixtures it
covers, with the device's first layout set to each:

| Fixture | RTF | Peak RSS | Transcript |
| --- | --- | --- | --- |
| sample.wav | 0.384 | 666 MB | Brown fox jumps over the lazy dog. . Blaststroke measures speech recognition on the phone and types it on the computer. |
| sample-de.wav | 0.611 | 648 MB | Der schnelle braune fuchs springt über den faulen hund . Ja erkennt sprache auf dem telephon und tippt sie auf dem computer . |
| sample-fr.wav | 0.334 | 629 MB | Rapide renard brun saute par dessus le chien paresseux. À bustro reconnaît la parole sur le téléphone et et la tape sur l'ordinateur. |
| sample-es.wav | 0.303 | 673 MB | El rápido zorro marrón salta sobre el perro perezoso. Que reconoce la habla en el teléfono y la escribe en el ordenador. |

It drops the opening article on English and French, and German keeps the old
`telephon` spelling. Russian is out of scope: Canary does not cover it.

## Omnilingual 300M CTC

The coverage entry: one 348 MB CTC model over 1600+ languages with no language
hint. It transcribes all five fixtures and loses to every dedicated entry on
all five. On the x86_64 AVD:

| Fixture | RTF | Peak RSS | Transcript |
| --- | --- | --- | --- |
| sample.wav | 0.476 | 773 MB | Rown fox jumps over the lazy dog blustroke measures speech recognition on the phone and types it on the computer |
| sample-ru.wav | 0.418 | 773 MB | Быстрая корищнегое лиса прыгает через ли неевую собаку блюстрок распознает речной телефоне и печатает ее на компьютере |
| sample-de.wav | 0.395 | 773 MB | Der snelle braune fuchs spring über den fawen hund lustroke er ken sprache af dem telefon un tipsy af dem komputer |
| sample-fr.wav | 0.462 | 773 MB | Lerapide enard brun saute par-dessus le sien paresseux sro reconnaît la parole sur le téléphone et la tape sur l'ordinateur |
| sample-es.wav | 0.446 | 801 MB | L rápido zorromarón salta sobre el perro perezoso k reconoce la habla en el teléfono y la escribe en el ordenador |

The failure mode is word boundaries: `Lerapide enard`, `zorromarón`, `er ken`.
German is the worst — `tipsy af dem komputer` for `tippt sie auf dem computer`.
It is offered as coverage, never as a default, and a dedicated entry beats it
on every layout the dongle carries.

## TinyASR

The arm64-v8a release includes [TinyASR](https://github.com/dkaraush/tinyasr/tree/39021c5372df3d311c9968583c60331e03ab097b)
and sherpa-onnx. Debug builds also support the x86_64 AVD. The combined app is GPL-3.0-or-later.
Gradle runs `just android native` at packaging time; the pinned upstream source,
headers and license come from a partial Git fetch, without the model collection.
The app checks both compressed downloads against the catalog and expands them
only for loading. Only the standalone Linux evaluation needs a local checkout.

```bash
just android samples                        # standard synthetic WAVs, if missing
just android technical-samples              # English and mixed Russian TTS
just android tinyasr-eval ~/projects/clone/tinyasr  # optional host run, C API 10
just android tinyasr-probe                  # compare on a disposable AVD
just android install                        # same APK on the phone
just device speech-probe                    # replay the same fixtures, plus paced runs
```

Select **TinyASR int4** in Models. The `en-ru-uk` pack and Silero VAD total
35.34 MB. The first layout selects Russian or English, with English the fallback;
Ukrainian has no entry in the app's language registry yet. This is **one language
per session**, not code-switching. The streaming adapter combines `open` and
`tail`, keeps frozen prefixes, and flushes on the segment cap and Pause. It never
runs paragraph replacement over text already sent. No hotword biasing yet.

Greedy WAV probes, wall time including the final flush but not model loading:

| Fixture | TinyASR RTF / peak RSS | Existing live engine RTF / peak RSS |
| --- | --- | --- |
| Honor, English, 7.52 s | 0.538–0.550 / 247–249 MB | Zipformer int8 0.115–0.131 / 288–289 MB |
| Honor, Russian, 8.00 s | 0.539–0.570 / 251 MB | T-one 0.221–0.222 / 632 MB |
| x86_64 AVD, English | 0.736 / 226 MB | Zipformer int8 0.270 / 307 MB |
| x86_64 AVD, Russian | 0.702 / 253 MB | T-one 0.230 / 621 MB |

Both TinyASR timelines reconstruct the displayed text. English keeps the opening
and punctuation but writes `Blus-stroke`. Russian gets `Блюстроук` and `её` but
makes T-one's `леса` mistake; GigaAM gets `лиса`.

Both eSpeak technical clips returned nothing from TinyASR. Regenerating the
same texts with Supertonic 3 (`TTS_MODEL=supertonic`, `TTS_VOICE=M1`, language
`en` or `ru`) produced intelligible results on host, emulator and Honor. In
Russian mode TinyASR wrote `Добавь новый метод в Dictation Service и запусти
Just Android Lint. Потом открой pull request на GitHub.` T-one transliterated
the English terms. This is a useful result for embedded names, not a promise
of verbatim code or automatic language switching.

Host beam 4, 100 ms chunks: English, Russian, French, German and Spanish all
produced punctuated sentences. First partials arrived at 0.4, 0.8, 1.0, 0.7 and
0.4 seconds of audio respectively. Replacing the changed suffix at each tick
would erase 160 characters for 127 final characters in English, versus 20 for
120 in Russian. These are replay estimates, not measured BLE keystrokes.

In two Honor runs paced at 100 ms per chunk, English produced a first partial
in 443–445 ms (feed RTF 0.519–0.524, peak 258–260 MB). Six Russian clips with
two seconds of silence after each took 60.18 s for 60 s of input, first partial
450–484 ms, feed RTF 0.544–0.555, peak 283–285 MB. The first two repetitions
retained the brand; the other four dropped it. The minute-long runs estimated
549–570 suffix deletions for 684 final characters. These
are synthetic WAV measurements, not mic capture or actual dongle traffic.
TinyASR saves memory and adds punctuation at a real CPU and revision cost;
Zipformer remains the English default.
