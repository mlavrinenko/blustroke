#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Download and select better STT models",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    12,
  )[catalog and fp32 option shipped; accented A/B is the maintainer's step],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + related("add-a-selectable-second-engine.typ")[engine choice]
    + depends-on("manage-the-stt-model-inside-the-app.typ"),
)

== AS-IS

- The app downloads and verifies exactly one model, the 2023-06-26 int8
  streaming zipformer. Recognition is weak on non-native, accented English,
  and there is no way to try a larger model or a 2-pass final without a
  rebuild.

== TO-BE

- The app has a model catalog: each entry names a model with its size,
  streaming or 2-pass mode, language and expected speed and memory. The user
  can download, activate and delete entries at runtime, with progress and
  pinned hashes, and the choice survives a restart.
- At least one higher-accuracy English option ships: a larger streaming model,
  or the 2-pass pattern where a streaming draft is rewritten by an offline
  final pass.

== Plan

+ Define the catalog entry format (id, files and sha256, size, mode, language,
  measured RTF and RAM) and store the active choice in settings, building on
  the existing catalog asset and `ModelStore`.
+ Add the 2023-06-26 fp32 encoder, or a larger int8, as a downloadable
  streaming entry, and a 2-pass entry (streaming draft plus an offline final
  that rewrites the line).
+ Measure each on the Honor with an accented sample and mark the default entry
+ in the UI.
+ Add a picker: active model, download and delete, and a plain note on accuracy
  against latency and memory.

== Acceptance

+ From a fresh install, a user downloads a second model, switches to it,
  restarts the app, and it is still active.
+ On an accented recording, the larger or 2-pass model recognisably beats the
  bundled int8 default, and the measurement is written down.
+ A wrong hash is rejected, and deleting the active model falls back to the
  bundled default.
+ `just check` and `just android-test` are green.


== Outcome

- The catalog is now INI-style sections: `[model <id>]` with `name`, `size`,
  `mode`, `language`, `rtf`, `memory`, `default`, plus
  `file <role> <name> <sha256> <url>` lines. One tracked source: the app parses
  it in `ModelCatalog.kt`, and bash reads it through `just android-catalog-files`
  (awk). `android-models` fetches the default, `just android-model <id>` any
  entry (`all` for every one), and `android-push-models` pushes
  `models/sherpa/<id>/`.
- Added `zipformer-en-fp32` (~265 MB, full-precision encoder/joiner from the
  same repo, sharing the decoder and tokens). Honor measurements: int8 RTF
  0.090-0.093, init ~3.0-3.3 s, peak RSS 253-316 MB; fp32 RTF 0.144, init
  3.7 s, peak RSS 548 MB. The synthetic sample transcribes identically on both,
  so accuracy only separates on the maintainer's accent.
- Chose fp32 over a 2-pass rewrite: same architecture, no new recognizer code,
  and it fits the phone. `mode`/`ModelMode` already carry `2pass`, so a 2-pass
  entry needs no format change.
- Storage moved to `getExternalFilesDir(null)/models/<id>`; legacy flat files
  are hash-checked and migrated in place on first launch, confirmed on the
  Honor. Verified: download the fp32 entry, activate it, restart (still
  active), run the WAV path, delete while active (falls back to the default and
  rewrites SharedPreferences). `--ez download true` still drives the active
  entry.
- The accented A/B remains the maintainer's step; steps are in
  `android/README.md` section "Accuracy A/B (maintainer)". A `pm clear`-wiped
  install was not exercised, and no 2-pass entry ships.
- Commits d29ba7a, c563cee, 5a434a4.


== Non-goals
- Selecting a different engine; that is `add-a-selectable-second-engine`.
- Non-English models; a language picker is a later step.
- Cloud or network STT, and training or fine-tuning on the device.

== Files

- android/
- Justfile
- ROADMAP.md
- CHANGELOG.md

== Risks

- A larger model may push the 4 GB Honor below real time or exhaust memory;
  measure before making it the default.
- Accent quality is a model property, not a setting; be honest in the UI about
  what each entry does.
- Downloads need retry and resume, a pinned hash and a fallback mirror.
