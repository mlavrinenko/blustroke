#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Stand up the Compose shell and design tokens",
  priority: 9,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    12,
  )[Compose shell, tokens and three destinations verified on the Honor],
  links: related(
    "redesign-the-phone-app.typ",
  )[implements]
    + depends-on("redesign-the-phone-app.typ"),
)

== AS-IS

- The app is one programmatic-View Activity (`MainActivity.kt`, 762 lines) with
  a temporary screen: a status line, a transcript TextView, buttons and a key
  row. There is no navigation, no design-token layer and no light or custom
  theme.

== TO-BE

- A Compose shell hosts three destinations (Dictate, Models, Settings) behind a
  bottom navigation bar, with the prototype's token set: true-black dark by
  default, light, and a user-defined palette.
- Each destination starts as a placeholder or a minimal working version of
  today's screen, so dictation keeps working while the screens are rebuilt one
  by one.

== Plan

+ Spike Compose on AGP 9.4's built-in Kotlin (the compose compiler plugin and
  the Material 3 dependency); if it cannot attach cleanly, fall back to Views
  plus Material Components and record that in the Outcome.
+ Put the prototype's tokens in one Kotlin file and wrap the app in
  `BlustrokeTheme`, with dark and light schemes and a custom scheme.
+ Persist the theme mode and a custom palette in SharedPreferences (its
  synchronous read avoids a first-frame flash) and seed dark by default.
+ Add the three-destination bottom navigation and route each to a screen; give
  Dictate the minimal controls that keep dictation working.
+ Leave `DictationService`, `DongleLink`, `FrameTransport` and the codec
  untouched.

== Acceptance

+ The app builds, installs and runs on the Honor; the bottom bar switches the
  three destinations.
+ Dark, light and a custom palette apply, and the choice survives a restart.
+ The existing end-to-end dictation still works.
+ `just check`, `just android-test` and `just android-build` are green.


== Outcome

- Jetpack Compose works under AGP 9.4's built-in Kotlin: the compose compiler
  plugin 2.2.10 attaches with `buildFeatures.compose = true`, so no Views
  fallback was needed.
- Compose BOM 2025.06.01 was pinned back from the latest because the newest
  Compose needs compileSdk 37; with it, `ui` 1.8.3 and `material3` 1.3.2,
  plus activity-compose 1.11.0 and lifecycle-runtime-compose 2.9.4.
- `ui/DesignTokens.kt` holds both palettes; `BlustrokeTheme`, `ThemePrefs` and
  `ThemeController` carry the scheme; the behavior in `MainActivity.kt` moved
  unchanged into `DictationController.kt`, and `AppShell.kt` hosts the three
  destinations.
- Verified on the Honor: all three destinations switch; dark, light and a
  custom primary persist across a force-stop and relaunch; the service starts
  and stops cleanly (`recognizer ready 3433 ms`, link `version 1`, bond yes).
- Commits 0776bc5, 65f863d, 3387b0d, 91abdb0, 16f0991.
- Open: the adb test extras only re-fire on a fresh launch because there is no
  `onNewIntent`; folded into the Dictate screen task.


== Non-goals
- Rebuilding the Dictate, Models and Settings screens in full; those are the
  next tasks.
- Any change to BLE, HID, STT or model-download behavior.

== Files

- android/build.gradle.kts
- android/app/build.gradle.kts
- android/app/src/main/java/com/blustroke/app/
- android/app/src/main/res/

== Risks

- AGP 9.4 applies Kotlin itself, so the Compose compiler plugin may not attach;
  the fallback is Views plus Material Components.
- Compose and Material add dependencies to an app that so far has none, and
  grow the APK.
- A Compose rewrite can quietly drop an existing behavior; keep the service
  wiring and prove dictation again on the phone.
