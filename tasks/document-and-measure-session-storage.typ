#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Document and measure session storage",
  priority: 4,
  tags: ("android", "sessions", "docs"),
  status: accepted(2026, 9, 20),
  links: related(
    "record-and-reopen-dictation-sessions.typ",
  )[child of the session storage umbrella],
)

== AS-IS

docs/android-diarization.md documents a ten-minute RAM buffer; there is no
page for sessions, storage layout or retention, and no measured write cost.


== TO-BE

docs/android-sessions.md documents the storage layout, the switch,
continuation, retention and privacy; android/README.md, ROADMAP.md and
CHANGELOG.md link it; the disk cost and a long-session re-diarization are
measured on the Honor.


== Plan

+ Write docs/android-sessions.md (layout, switch, open/continue, privacy:
  recordings never leave app storage).
+ Measure write cost per hour and re-diarization RTF/RAM on the Honor over
  a session longer than ten minutes.
+ Update android/README.md, ROADMAP.md, CHANGELOG.md and outdatty.


== Acceptance

+ The doc's numbers reproduce with a documented command.
+ privacy and secrets gates are green; android/README.md links the page.


== Non-goals

- Exporting or playing recordings.


== Files

- docs/android-sessions.md (new)
- android/README.md
- ROADMAP.md
- CHANGELOG.md
- docs/android-diarization.md
- outdatty.yaml


== Risks

- README and ROADMAP sit at their line caps; trim while editing.

