#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Spike the 2026 STT model landscape",
  priority: 4,
  tags: ("android", "stt"),
  status: done(
    2026,
    12,
    5,
  )[the engine already carries every 2026 family; the gap is the app's ModelFamily enum and the catalog, not a sherpa bump. GigaAM and Parakeet share one new family arm, Canary and Omnilingual one each, Rumble-2-Flash and Nemotron 3.5 are catalog entries, and the v2.0.3 bump is for correctness, not capability.],
  links: related("add-gigaam-v4-as-an-offline-transducer.typ")[first, and the new arm]
    + related("bump-sherpa-onnx-to-2-0-3.typ")[the correctness fixes]
    + related("add-parakeet-tdt-0-6b-v3.typ")[the accuracy flagship]
    + related("add-rumble-2-flash.typ")[catalog-only]
    + related("add-nemotron-3-5-streaming.typ")[the live upgrade]
    + related("add-canary-180m-flash.typ")[the cheap multilingual]
    + related("add-omnilingual-300m-ctc.typ")[the coverage moonshot]
    + related("honor-the-beam-choice-on-an-offline-nemo-transducer.typ")[the beam the bump buys],
)

== AS-IS

The catalog's newest recognizers are Qwen3-ASR (Oct 2026) and Moonshine v2
(Feb 2026). The engine is pinned at sherpa-onnx v1.13.8 (2026-09-10) while
upstream is at v2.0.3 (2026-11-22), and nobody has checked which 2026 models
the pinned tag can already run. The app's known weakness is accented English,
and its language coverage is en, ru and zh while the dongle carries us, ru, de,
fr and es layouts.

== TO-BE

A decision on which 2026 models to add, with each candidate's download size,
license, published WER, sherpa family and app-side cost, and a shortlist that
fits the Honor. The reasoning lives in `docs/android-models.md`; the work it
implies is filed as tasks.

== Time-box

One session, no device: the Honor was not attached, so nothing here is a
measurement on this phone.

== Plan

+ Read the vendored Kotlin API and the v1.13.8 C++ config headers to see which
  families the pinned tag already exposes.
+ Diff the v1.13.8 and v2.0.3 Kotlin APIs to price the bump.
+ Inventory the `asr-models` release assets for 2026 entries, with sizes.
+ Read each candidate's model card for languages, license and published WER.
+ Write the landscape and the shortlist into `docs/android-models.md`.

== Acceptance

+ Every candidate in the doc names its family, download size and license, and
  either its WER with the test set it comes from or why there is none.
+ The doc separates what the engine can run from what the app exposes.
+ The follow-up work is filed, not left in the doc.

== Outcome

- The pinned engine is not the constraint. v1.13.8's vendored Kotlin API is
  byte-identical to upstream and already carries `canary`, `cohere-transcribe`,
  `omnilingual`, `funasr-nano`, `medasr`, `zipformer-ctc`, `wenet-ctc`,
  `nemo-ctc`, `qwen3-asr` and `moonshine` v2; the native library's JNI has the
  same set. `ModelFamily` is the only gate.
- A NeMo transducer needs no new catalog key either: the package's ONNX
  metadata carries `model_type=EncDecRNNTBPEModel`, which the recognizer
  dispatches on, and GigaAM's `is_giga_am=1` overrides the feature config to 64
  mel bins before the first stream exists. The app's hardcoded 80 is replaced,
  not fought. The family arm still sets `modelType = "nemo_transducer"`, or the
  recognizer warns and loads the model once to read the type.
- First, because it is the one that gets used: *GigaAM v4 ru-en* (SberDevices,
  MIT, 236 MB) is one `nemo-transducer` family arm plus a catalog entry, and it
  is the best Russian model available. Its Golos numbers are the best
  published Russian WER in the shortlist, and the e2e head adds punctuation
  and casing; the GigaAM task re-measures it against `t-one-ru` on the same
  fixture, because published WER is not this phone's.
- Cheapest win: *Rumble-2-Flash* (Reson8, Apache-2.0, 628 MB, 45 languages) is
  a Qwen3-ASR export with the app's existing file layout, so it is a catalog
  entry alone. Open ASR Leaderboard English 6.60, de 5.52, es 3.73, fr 7.21.
- Accuracy flagship: *Parakeet TDT 0.6B v3* (NVIDIA, CC-BY-4.0, 640 MB, 25
  European languages) reuses GigaAM's arm and needs the de/fr/es tags. FLEURS
  en 4.85, de 5.04, fr 5.15, es 3.45, ru 5.51.
- Biggest UX change: *Nemotron 3.5 ASR Streaming 0.6B* (NVIDIA, OpenMDW-1.1,
  651 MB, 40 locales including all five layouts) is a streaming transducer, so
  it is a catalog entry too — but a 0.6B encoder on the Honor may not hold real
  time, and the per-stream language hint needs
  `OnlineStream.setOption("language", …)`, which the vendored API has.
- Coverage: *Omnilingual 300M CTC v2* (Meta, Apache-2.0, 348 MB, 1600+
  languages) needs one `omnilingual` arm. *Canary 180M flash* (NVIDIA,
  CC-BY-4.0, 198 MB, en/de/fr/es) needs one `canary` arm and a language hint.
- Ruled out: Cohere Transcribe (2B, 2.7 GB), Kroko (CC-BY-SA, no published
  WER), ZIPA (phone recognition), MedASR/TeleSpeech/FireRedASR2 (single-domain
  or Chinese-only), Whisper turbo and distil-large (too slow on this phone).
- The v2.0.3 bump buys correctness, not capability: the moonshine v2 attention
  mask, byte-level-BPE character loss in Cohere, `modified_beam_search` for
  NeMo TDT, hotwords for streaming NeMo transducers, and NeMo's mel guard. The
  catalog's `moonshine-base-en-v2` entry predates the mask fix. The TDT fix
  needs the offline path to read the beam choice, which is its own task.
- Sizes in this outcome are the sum of the files the app downloads, which is
  what the picker shows; the release tarball is about a third smaller.

== Non-goals

- Measuring on the Honor; no device was attached.
- Training or fine-tuning.
- Cloud STT.

== Files

- docs/android-models.md
- tasks/bump-sherpa-onnx-to-2-0-3.typ
- tasks/add-gigaam-v4-as-an-offline-transducer.typ
- tasks/add-parakeet-tdt-0-6b-v3.typ
- tasks/add-rumble-2-flash.typ
- tasks/add-nemotron-3-5-streaming.typ
- tasks/add-canary-180m-flash.typ
- tasks/add-omnilingual-300m-ctc.typ
- tasks/honor-the-beam-choice-on-an-offline-nemo-transducer.typ

== Risks

- Published WER is not this phone's WER, and the test sets differ per card, so
  the table ranks candidates within a family, not across them.
- A 0.6B streaming encoder may not hold real time on the Honor; the live path
  paces at audio rate, so RTF must stay well under 1.
- OpenMDW-1.1 and CC-BY-SA are not OSI licenses; the app downloads weights at
  runtime rather than redistributing them, but the catalog should say so.
