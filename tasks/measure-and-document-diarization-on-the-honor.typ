#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Measure and document diarization on the Honor",
  priority: 4,
  tags: ("android", "stt", "diarization"),
  status: accepted(2026, 9, 20),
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

+ Add a synthetic two-voice fixture to the samples recipe (a second TTS
  voice, never a real recording) and a headless diarization probe extra.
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
- docs/android-diarization.md (new)
- android/app/src/main/assets/model-catalog.txt
- android/README.md
- ROADMAP.md
- CHANGELOG.md

== Risks

- Two TTS voices may be acoustically too close for a clean fixture; fall
  back to different languages or a pitch-shifted copy.
