#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Manage the STT model inside the app",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    12,
  )[in-app download verified on the Honor; audible run is the user's check],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 5]
    + depends-on("dictate-through-a-foreground-service-with-a-toggle.typ"),
)

== AS-IS

- The 73 MB streaming model is pushed to the device by `just
  android-push-models`; a fresh install with no adb cannot dictate and only
  sees a "missing model" message.


== TO-BE

- The app checks for the model, and can fetch it over HTTPS with a progress
  indicator and a pinned hash, or use a bundled copy if one ships. No Play
  services and no adb are needed after install.


== Plan

+ Detect the model files and their expected hashes in the app's external
  files dir.
+ Add a download action with progress and a pinned URL plus sha256 per file,
  reusing the hashes already recorded in the `android-models` recipe.
+ Decide bundle-versus-download given the 73 MB size: bundle only if the APK
  stays reasonable, otherwise download with a clear one-tap flow.
+ Keep the adb push path for development.


== Acceptance

+ From a fresh install with network, the app obtains the model and dictation
  starts, with no adb.
+ A failed or interrupted download can be retried and a wrong hash is
+ rejected.


== Outcome

- One tracked catalog drives everything: `android/app/src/main/assets/model-catalog.txt`
  (`role name sha256 url`), parsed by `ModelCatalog.kt` and read by
  `just android-models`; `SherpaSession`/`DictationService` no longer repeat
  file names.
- `ModelStore.missing` hashes each file, so an absent or corrupt file counts as
  missing; `ModelDownloader` writes `<name>.part`, verifies the sha256, then
  renames; a wrong hash throws and deletes the part; retryable on failure.
  Listen stays disabled until the phase is `READY`. `INTERNET` is the only
  added permission, and the adb push path still works.
- Verified on the Honor: `pm clear` plus a fresh install showed "model missing"
  with Listen disabled; the download reported per-file progress and all four
  hashes matched; killing Wi-Fi mid-transfer gave a retryable error with an
  empty files dir (no `.part` left, never renamed); the retry reached ready and
  the WAV probe ran at RTF 0.089. Audible dictation onto the host remains the
  user's check, since it needs a voice.
- Pins (base `https://huggingface.co/csukuangfj/sherpa-onnx-streaming-zipformer-en-2023-06-26/resolve/main/`):
  encoder int8 `0d072fd4…740187`, decoder `7bf787f9…3ee6ef`,
  joiner int8 `d944208d…d6e297`, tokens `49e3c264…1b2316fb`.
- Commits 8499581, dcf3baf, dc9d88a; `just check` and `just android-test` green.


== Non-goals

- Additional engines or models beyond the measured sherpa default.
- Non-English models.


== Files

- android/
- Justfile


== Risks

- Large downloads on a phone need a resumable or retryable flow.
- Mirrors can disappear; the hash pin plus an alternate URL is the mitigation.
