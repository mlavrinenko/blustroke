#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a diarization engine choice",
  priority: 7,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[Two bundles installed on the Honor (CAM++ and ERes2Net) and the Settings radio switched between them (diarization\_bundle=pyannote-eres2net-int8). The probe logs the chosen engine and its tuning: 'diarization engine: pyannote-eres2net-int8 (threshold 0.50, match 0.50, floor 0.25, on 0.30, off 0.50, cap 8)'. Fixed the probe's prefs seeding: a \<string> pref must be written as element text, not a value attribute, or the bundle fell back to the default. First numbers on the en+zh fixture at cap 8: CAM++ RTF 0.050, bundle +152 MB, 66/66 words; ERes2Net RTF 0.131, +291 MB, 66/66. TitaNet and WeSpeaker are not installed or measured yet; that is the measurement task, which also replaces the catalog estimates.],
  links: related(
    "improve-diarization-quality.typ",
  )[child of the diarization quality umbrella],
)

== AS-IS

One `[diarization pyannote-eres2net-int8]` bundle is hardwired in the
catalog and the settings screen has no engine choice. The only embedder is
the Mandarin-domain ERes2Net 200k model, whose English separation is poor.


== TO-BE

The catalog may carry several `[diarization <id>]` bundles, each with
`name`, `size`, `rtf`, `memory`, `languages`, an optional `default true`
and tuning keys (`threshold`, `match`, `floor`, `min_duration_on`,
`min_duration_off`). Settings -> Diarization lists every bundle with its
install state and a radio choice; the chosen id persists; the RAM gate,
the service plan and the probe all use the chosen bundle.


== Plan

+ Parse a list of bundles (exactly one default) with per-bundle tuning in
  ModelCatalog; tests cover duplicates, a missing default and unknown keys.
+ Carry the chosen id in DiarizationPrefs, expose bundles and choice
  through DictationController, and key the service plan on the choice.
+ List the bundles in the settings section with download, delete and radio
  controls; add strings in en, ru and zh.
+ Add CAM++ zh_en, TitaNet-small and WeSpeaker ResNet34-LM bundles to
  model-catalog.txt with pinned sha256; let the probe script take a bundle.


== Acceptance

+ Two bundles install on the Honor and the radio switches between them;
  the probe log names the chosen bundle and its tuning values.
+ Catalog parsing rejects a second default and a missing default; tests and
  `just android lint` are green.


== Non-goals

- Changing the speaker book or the embedding aggregation (sibling task).


== Files

- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/DiarizationPrefs.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/DiarizationSection.kt
- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/res/values/strings.xml
- scripts/android-diarization-probe.sh


== Risks

- Four bundles inflate the settings screen; keep the copy short.

