#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add the blustroke mark in the app and on the launcher",
  priority: 4,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    13,
  )[mark and launcher icon landed; verified on the Honor in dark and light],
  links: related(
    "redesign-the-phone-app.typ",
  )[restores the frozen prototype's identity],
)

== AS-IS

- The manifest declares no `android:icon`, so the launcher falls back to the
  platform default. `res/drawable/ic_mic.xml` is the app's only own vector and
  serves the dictation notification.
- The prototype draws the mark in `var/prototype/index.html` (line 920,
  `const LOGO`): a rounded tablet outline with a pulse line, a 48-unit
  viewBox, stroke width 3, tinted primary `#5BD8C7`. It renders as a 28dp
  top-bar brand and a 64dp pairing logo there. The app shows neither:
  `ui/AppShell.kt` has no top bar and `ui/settings/Pairing.kt` opens straight
  into the title.


== TO-BE

- One geometry, three surfaces: a Compose `ImageVector` for the in-app mark,
  an Android vector for the adaptive-icon foreground, and its monochrome twin
  for themed icons. No bitmap assets.
- The manifest points `android:icon` and `android:roundIcon` at an adaptive
  icon: `@color/oled_black` background, the mark as foreground, a monochrome
  layer for Android 13+ themed icons. minSdk 29 makes `mipmap-anydpi-v26` the
  only density set needed.
- In the app the mark sits where the prototype put it: a 28dp mark plus the
  `blustroke` name as a slim brand row at the top of the shell, over all
  three destinations, and a 64dp mark above the title on the pairing overlay.
  Both tint with `LocalBlustrokeColors.primary`.
- The prototype file is then safe to delete, as the redesign task said.


== Plan

+ Trace the `LOGO` geometry into a shared Compose vector, following the
  `ImageVector.Builder` pattern at `ui/dictate/DictateScreen.kt:87`, and
  render it primary-tinted.
+ Add the adaptive-icon resources, wire `android:icon` and `android:roundIcon`,
  and check `just android-build` reports no resource errors.
+ Add the shell brand row and the pairing mark; check the launcher, all three
  destinations and the overlay on the Honor, in dark and light themes.
+ Run `just check` and `just android-test`; check both are green.


== Acceptance

+ The Honor's launcher shows the mark for `com.blustroke.app`, and a themed
  icon uses the monochrome layer on Android 13+.
+ The pairing overlay shows the 64dp mark above the title; the shell shows the
  28dp mark and the `blustroke` name over all three destinations, legible in
  both themes and tinted with the primary token.
+ No PNG or other binary asset is added; `just android-build`, `just check`
  and `just android-test` are green.


== Non-goals

- Replacing `ic_mic` as the notification's small icon.
- Store listing art (512px icon, feature graphic).
- The `moonshine` probe module's launcher icon.


== Files

- android/app/src/main/AndroidManifest.xml
- android/app/src/main/res/mipmap-anydpi-v26/
- android/app/src/main/res/drawable/
- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/Pairing.kt


== Risks

- A 3/48 stroke can vanish at launcher size; check on the device and thicken
  the foreground if the mark reads weak.
- The shell brand row costs vertical space on the Dictate screen; if it
  crowds the transcript, keep the mark in the overlay and the launcher only.


== Outcome

- Commit 86e8928.
- `ui/BlustrokeMark.kt`: the prototype's `LOGO` as a two-path, round-stroked
  Compose `ImageVector` (48-unit viewBox, 3-unit stroke), tinted by callers.
- `res/drawable/ic_launcher_foreground.xml` and `…_monochrome.xml`: the same
  paths under a 108-unit viewport (`translate 18`, `scale 1.5`); the
  foreground strokes the brand primary (`DesignTokens.dark.primary`,
  `#5BD8C7`) because an adaptive-icon foreground is not tinted, while the
  monochrome layer stays colourless for the system to tint.
  `mipmap-anydpi-v26/ic_launcher{,_round}.xml` point `android:icon` and
  `android:roundIcon` at the OLED-black adaptive icon with both layers.
- `AppShell.kt`: a `BrandBar` top bar with a 28 dp primary mark and the
  `blustroke` name; `settings/Pairing.kt`: a 64 dp mark above the title.
- `BlustrokeMarkTest`: the 48-unit viewBox and both path parses.
- Verified on the Honor (Android 10): brand row in dark and light, pairing
  overlay mark, adaptive icon in App info. The Android 13+ themed-icon path
  and the launcher's own mask are not exercised on API 29; the monochrome
  layer is present for a 13+ device.

