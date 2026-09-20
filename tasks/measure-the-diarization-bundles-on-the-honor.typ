#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Measure the diarization bundles on the Honor",
  priority: 4,
  tags: ("android", "stt", "diarization"),
  status: accepted(2026, 9, 20),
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

