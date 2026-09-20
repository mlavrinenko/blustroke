#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Measure and document diarization on the Honor",
  priority: 4,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[Measured on the Honor: bundle RTF 0.13 aggregate (0.131 at cap 8, 0.133 at cap 2), incremental peak RSS +288/+294 MB (catalog memory 290), 0.7-2.4 s per segment, 66/66 words at both caps. Deviations: the TTS lab was down, so the fixture was built by the recipe's own concatenation from the cached per-language clips (byte-reproducible, no server needed); the wavfile extra, probe script, recipe, catalog rtf key and their tests were added beyond the filed Files list; the 0.5 match threshold stays fixture-tuned.],
  links: depends-on(
    "diarize-finalized-segments-with-session-stable-speaker-ids.typ",
    "colorize-words-and-export-diarization-from-the-dictate-screen.typ",
  )
    + related(
      "add-opt-in-speaker-diarization.typ",
    )[child of the diarization umbrella],
)

== AS-IS

The diarization bundle's RTF and memory figures are estimates, no synthetic
two-voice fixture exists, and no page describes the mode.

== TO-BE

The catalog carries measured RTF and memory for the diarization bundle,
`docs/android-diarization.md` documents the design, the model choice, the
costs, the latency and the settings, and android/README.md, ROADMAP.md and
CHANGELOG.md point at it.

== Plan

+ Add a synthetic two-voice fixture to the samples recipe — the English and
  Chinese TTS clips concatenated with silence, never a real recording — with
  a turn table, and a headless probe: a `wavfile` intent extra and
  `just android diarize-probe`.
+ Measure RTF, peak RSS, per-segment latency and speaker accuracy on the
  Honor at caps 2 and 8, and put the numbers in the catalog and the doc.
+ Document the export formats, the RAM gate and the cap and color settings;
  update android/README.md, ROADMAP.md and CHANGELOG.md.

== Acceptance

+ The doc's numbers reproduce with the documented command and match the
  catalog fields.
+ The fixture is synthetic and `just privacy-check` stays green.
+ The docs are linked from android/README.md.

== Non-goals

- The maintainer's accented-speech A/B.

== Files

- scripts/say.sh
- scripts/android-diarization-probe.sh (new)
- .just/android.just
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/test/java/com/blustroke/app/ModelCatalogTest.kt
- android/app/src/test/java/com/blustroke/app/DiarizationPrefsTest.kt
- android/app/src/main/assets/model-catalog.txt
- docs/android-diarization.md (new)
- android/README.md
- ROADMAP.md
- CHANGELOG.md
- outdatty.yaml, outdatty.lock

== Risks

- Two TTS voices may be acoustically too close for a clean fixture; fall
  back to different languages or a pitch-shifted copy. Settled: the
  English/Chinese pair separates, two renders of one engine do not.
- A first fixture build needs the TTS lab; later ones concatenate the cached
  per-language clips, so the recipe stays offline once they exist.
