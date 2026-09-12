#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Download and select better STT models",
  priority: 5,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 12),
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + depends-on("manage-the-stt-model-inside-the-app.typ"),
)

== AS-IS

- The app runs one model, the 2023-06-26 int8 streaming zipformer, pushed to
  the device by adb. Its recognition is weak on non-native, accented English,
  and there is no way to try a larger or different model without a rebuild and
  a new push.
- Both the sherpa and Moonshine probes already bundle a `libonnxruntime.so`,
  so more than one engine in one APK collides on the native library.

== TO-BE

- The app has a model catalog: each entry is an engine plus model with its
  size, streaming or 2-pass mode, language and expected speed and memory. The
  user can download, activate and delete entries at runtime, with progress and
  pinned hashes, and the choice survives a restart.
- At least one higher-accuracy English option is available for users who value
  accuracy over speed: a larger streaming model, or the 2-pass pattern where a
  streaming draft is rewritten by an offline final pass.
- The engine is selected at runtime behind the `SttEngine` seam, and the
  ONNX Runtime collision is resolved deliberately.

== Plan

+ Land `manage-the-stt-model-inside-the-app` first: detect, download and verify
  model files with no adb.
+ Define the catalog entry format (id, engine, files and sha256, size, mode,
  language, measured RTF and RAM) and store the active choice in settings.
+ Add the 2023-06-26 fp32, or a larger int8, streaming model and a 2-pass
  option (streaming draft plus offline final that rewrites the line), and
  measure both on the Honor with an accented sample.
+ Make `SttEngine` a real interface with engine selection, and resolve the
  `libonnxruntime.so` collision by either sharing one ORT or shipping a build
  flavor per engine; no `pickFirsts`.
+ Add a settings screen: active model, download and delete, and a plain note on
  accuracy against latency and memory.

== Acceptance

+ From a fresh install, a user downloads a second model, switches to it,
  restarts the app, and it is still active.
+ On an accented recording, the larger or 2-pass model recognisably beats the
  bundled int8 default, and the measurement is written down.
+ A wrong hash is rejected, and deleting the active model falls back to the
  bundled default.
+ The engine/packaging question is resolved and documented.
+ `just check` and `just android-test` are green.

== Non-goals

- Non-English models; a language picker is a later step.
- Cloud or network STT.
- Training or fine-tuning a model on the device.

== Files

- android/
- Justfile
- ROADMAP.md
- CHANGELOG.md

== Risks

- A larger model may push the 4 GB Honor below real time or exhaust memory;
  measure before making it the default.
- Two engines in one APK collide on `libonnxruntime.so`; flavors or a shared
  ORT is real work, not a packaging flag.
- Downloads need retry and resume, and every file needs a pinned hash and a
  fallback mirror.
- Accent quality is a model property, not a setting; be honest in the UI about
  what each entry does.
