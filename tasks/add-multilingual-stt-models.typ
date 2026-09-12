#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add multilingual STT models",
  priority: 7,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 13),
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1]
    + related("add-profiles-per-remote-machine.typ")[language per profile],
)

== AS-IS

- The catalog holds two English models. Nothing else can be downloaded, and a
  mixed-language utterance has no answer.

== TO-BE

- The catalog carries other languages and multilingual models. A single
  multilingual model handles code-switching inside one utterance; per-language
  models remain an option for quality. Language is a profile setting.
- The offline multilingual families (Whisper, SenseVoice, Parakeet) are
  candidates for the 2-pass final rather than for streaming; streaming
  multilingual options depend on what sherpa-onnx publishes.

== Plan

+ Survey streaming and offline multilingual models sherpa-onnx supports, with
  sizes, licences and their code-switch behaviour.
+ Add at least one non-English streaming entry and one multilingual entry to
+ the catalog with pinned hashes and measured RTF and memory on the Honor.
+ Make the language or model a profile field, and state per entry what it can
+ and cannot mix.
+ Revisit the case handling: `CaseNormalizer` is English-shaped.

== Acceptance

+ A non-English entry downloads and transcribes its language on the Honor, with
+ numbers recorded.
+ A multilingual entry transcribes a mixed-language sample, and the limits are
+ written down.
+ No UI text promises more coverage than the shipped entries deliver.

== Non-goals

- Training or fine-tuning.
- Cloud STT.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/
- android/README.md
- ROADMAP.md

== Risks

- Model licences vary; check each before adding it.
- Downloads are hundreds of MB; keep the download and retry flow honest.
- Case and punctuation rules differ per language; do not force English rules.
