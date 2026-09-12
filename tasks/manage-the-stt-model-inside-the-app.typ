#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Manage the STT model inside the app",
  priority: 5,
  tags: ("android", "stt"),
  status: wip(2026, 9, 12)[building the in-app model download],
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


== Non-goals

- Additional engines or models beyond the measured sherpa default.
- Non-English models.


== Files

- android/
- Justfile


== Risks

- Large downloads on a phone need a resumable or retryable flow.
- Mirrors can disappear; the hash pin plus an alternate URL is the mitigation.
