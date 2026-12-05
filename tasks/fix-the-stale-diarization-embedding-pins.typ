#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix the stale diarization embedding pins",
  priority: 2,
  tags: ("android", "diarization"),
  status: done(2026, 12, 5)[both bundles fetch and verify; the probe re-run is the check],
  links: related("add-the-diarization-models-and-a-diarization-settings-section.typ")[the pins],
)

== AS-IS

Two of the four diarization bundles pin a sha256 that matches no file in
`csukuangfj/speaker-embedding-models`: CAM++ pins `aa3cfc16…ceba2` where the
repo serves `53cab20b…4574b`, and ERes2Net pins `e2d20482…e4053` where it
serves `78d4730a…3f672`. Both were wrong from the commit that added them, not
stale: no revision of either file ever hashed to the pinned value.

`just android model pyannote-campplus-int8` therefore fails its check, and the
in-app downloader throws on the same mismatch in `ModelStore.download`. CAM++
is the `default true` bundle, so the default diarization download is broken on
main. TitaNet, WeSpeaker, the shared segmentation model and the VAD pin all
match.

== TO-BE

Every bundle's pins match what its URL serves, so both the recipe and the
in-app downloader accept the files.

== Plan

+ Replace the two pins with the LFS oids the repo reports.
+ Fetch both bundles with `just android model` and confirm the check passes.
+ Re-run `just android diarize-probe` on the AVD for both bundles, since the
  content is what the check now admits.

== Acceptance

+ `just android model pyannote-campplus-int8` and `pyannote-eres2net-int8`
  fetch and verify.
+ The probe separates the four-voice fixture with both bundles.
+ `just fix-check` is green.

== Evidence

On the x86_64 AVD, `just android diarize-probe <bundle>` over
`sample-four-voices.wav` (42.46 s, four speakers), cap 8:

| Bundle | RTF | Peak RSS | Bundle cost | Speaker accuracy |
| --- | --- | --- | --- | --- |
| CAM++ | 0.471 | 780 MB | +117 MB | 88/88 words (100%) |
| ERes2Net | 0.599 | 823 MB | +163 MB | 88/88 words (100%) |

Both map the observed ids onto the fixture's turn table exactly. The cap-2 run
scores 42% for both, which is the expected ceiling when four speakers are
forced into two. These are emulator figures and do not replace the Honor's
`rtf` and `memory` lines.

== Non-goals

- Re-measuring `rtf` and `memory`; the files are the ones upstream has always
  served, so the numbers stand.
- Dropping the hash check, or making it a warning.

== Files

- android/app/src/main/assets/model-catalog.txt

== Risks

- An upstream re-upload breaks a pin again. The fix is to re-pin and re-run the
  probe, never to relax the check.
