#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Download and select better STT models",
  priority: 5,
  tags: ("android", "stt"),
  status: wip(2026, 9, 12)[adding the model catalog and accuracy options],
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
