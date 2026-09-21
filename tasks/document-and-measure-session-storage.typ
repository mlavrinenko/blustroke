#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Document and measure session storage",
  priority: 4,
  tags: ("android", "sessions", "docs"),
  status: done(
    2026,
    9,
    22,
  )[Honor: recorded 31.9 s / 510400 samples / 1020800 bytes, exactly 16 kHz at 2 bytes/sample (115.2 MB per recording hour); a stored 12-minute session re-diarized in one pass at RTF 0.31, +276 MB peak RSS, 144/144 words labelled. docs/android-sessions.md written; README, ROADMAP, CHANGELOG, the diarization page and the outdatty android-build group link it. privacy, secrets, outdatty, file-size and just check green. Deviations: no delete-all exists, so retention is documented as user-managed; the changelog's two pairing-timing entries were merged and its stale 10-minute re-diarization clause corrected to fit the 400-line cap.],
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

