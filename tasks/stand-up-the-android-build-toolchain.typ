#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Stand up the Android build toolchain",
  priority: 8,
  tags: ("android",),
  status: done(2026, 9, 12),
)

== AS-IS

- Phase 4 needs an installable APK on the Honor, but the host has no JDK,
  Gradle or Android SDK; only `adb` is reachable via
  `nix shell nixpkgs#android-tools`.
- No `android/` Gradle project exists, and the flake dev shell knows nothing
  about Android.
- The project builds from the Nix dev shell with mmz-gated `just` recipes, so
  the Android toolchain should be reproducible there too.


== TO-BE

- The flake dev shell provides a pinned JDK, Android SDK (platform and
  build-tools matching the app's compileSdk) and Gradle, so a debug APK
  builds without Android Studio.
- `android/` holds a minimal Kotlin Gradle project (one app module) that
  builds and installs on the Honor (Android 10 / SDK 29, arm64-v8a).
- AGENTS/CONTRIBUTING/ROADMAP record the chosen mechanism and how to add an
  SDK package.


== Plan

+ Confirm the nixpkgs mechanism for JDK + SDK + Gradle, including license
  acceptance and where the packages come from; record it in the flake.
+ Add the toolchain to the dev shell (or a dedicated `android` shell) and
  pin it in flake.lock.
+ Scaffold `android/` as a single Kotlin app module showing a static screen;
  no STT engine yet.
+ Add `just android-build` and `just android-install`, wire the gate arms
  (Kotlin has no cargo fmt/clippy; decide what mmz, outdatty and deny cover),
  and document the commands.
+ Build the APK and install it on the Honor over adb.


== Acceptance

+ From a clean checkout, `just android-build` produces a debug APK.
+ `adb install` on the Honor succeeds and the app opens (user confirms).
+ `just check` is green and the flake pins the SDK and Gradle versions.
+ No Android Studio or manual SDK manager step is required.


== Non-goals

- sherpa-onnx, microphone capture, or any STT engine (that is the spike task).
- Release signing, Play Store packaging, other platforms.
- The dongle firmware or the BLE protocol.


== Files

- flake.nix
- Justfile
- .mmz/config.yaml
- outdatty.yaml
- AGENTS.md
- CONTRIBUTING.md
- ROADMAP.md
- android/


== Risks

- nixpkgs' Android SDK may need fixed-output hashes or a license flag, and can
  be brittle across nixpkgs bumps.
- Gradle downloads dependencies from the network; a proxy may be needed.
- The SDK closure is multi-GB.


== Outcome

- `just android-build` produces `android/app/build/outputs/apk/debug/app-debug.apk`
  (2.5 MB) with AGP 9.4.0, Gradle 9.7.1, JDK 17 and compileSdk 36. AGP 9.4 has
  built-in Kotlin, so the module applies only `com.android.application`.
- `just android-install` pushes the APK and runs `pm install`; the Honor asks
  for an on-device confirmation each time, and the streaming `adb install`
  waited without returning. The app was installed and `MainActivity` opened on
  the Honor (user confirmed the static message).
- The SDK lives in the separate `android` dev shell and is exposed as
  `packages.androidSdk` so `nix-collect-garbage` keeps it. `just check` green.

