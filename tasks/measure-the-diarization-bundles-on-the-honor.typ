#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Measure the diarization bundles on the Honor",
  priority: 4,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    22,
  )[Added the four-voice en/ru/zh/es fixture (sample-four-voices.wav) to say.sh and made it the probe's default. On the Honor with the streaming int8 zipformer and no second pass, every bundle measured at cap 8/2: CAM++ 0.077 RTF +184 MB 85/85, ERes2Net 0.197 +357 MB 85/85, TitaNet 0.065 +320 MB 85/85, WeSpeaker 0.201 +210 MB 85/85 after a per-bundle match 0.75 (its 0.5 default merged the Chinese and Spanish voices, 40/85). Cap 2 folds every engine to 40/85. The catalog carries the rounded rtf/memory and docs/android-diarization.md the table; CAM++ stays the recommended default. WeSpeaker 0.75 also holds 100% on the en+zh and en+ru fixtures.],
  links: related(
    "improve-diarization-quality.typ",
  )[child of the diarization quality umbrella]
    + depends-on(
      "add-diarization-engine-choice.typ",
      "fix-the-speaker-book-and-embedding-aggregation.typ",
    ),
)

== AS-IS

One bundle was measured on a two-voice en+zh fixture; English and mixed
English/Russian separation are unmeasured, and the catalog carries
rtf/memory only for ERes2Net.


== TO-BE

`scripts/say.sh` writes mixed-language fixtures from the faex lab
(en+ru+en, and a four-voice en/ru/zh/es clip) with turn tables; the
headless probe scores every installed bundle at cap 8 and 2; per-bundle
rtf and memory land in model-catalog.txt and docs/android-diarization.md
carries the table plus the recommended default.


== Plan

+ Add the fixtures to say.sh from the cached per-language clips, with
  turn tables and no network beyond the lab.
+ Loop `just android diarize-probe <bundle>` over the installed bundles
  and caps; record RTF, latency, peak RSS and word accuracy.
+ Update the catalog fields and the doc table, then re-run the privacy
  and secrets gates.


== Acceptance

+ Every shipped bundle has measured numbers reproducible with the
  documented command, the doc table matches the catalog, the fixtures are
  synthetic and `just privacy-check` is green.


== Non-goals

- Public test clips; the fixtures stay synthetic and lab-generated.


== Files

- scripts/say.sh
- scripts/android-diarization-probe.sh
- android/app/src/main/assets/model-catalog.txt
- docs/android-diarization.md


== Risks

- TTS voices may still cluster by language rather than voice; the turn
  table only scores what the lab can render.

