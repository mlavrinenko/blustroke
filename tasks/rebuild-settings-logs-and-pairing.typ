#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild Settings, Logs and pairing",
  priority: 7,
  tags: ("android", "ui"),
  status: done(2026, 9, 12)[Settings, Logs and pairing rebuilt],
  links: related(
    "redesign-the-phone-app.typ",
  )[implements]
    + depends-on("stand-up-the-compose-shell-and-design-tokens.typ"),
)

== AS-IS

- Pairing steps, theme state and diagnostics are scattered across the temporary
  screen, and there is no in-app log view.

== TO-BE

- Settings holds a pairing row (pair, forget, and the SW1 steps) with the
  old-firmware warning, the theme picker (Dark default, Light, Custom), a
  custom colour editor over the tokens that derives an on-colour and blocks
  text below 4.5:1, a disabled English language row, and a Logs entry.
- Logs is a full-screen scrollable ring buffer of link, service, frame and
  download events with an info/warn/error filter and a copy action.
- A first-run pairing overlay follows the same steps and appears once.

== Plan

+ Add a small in-app log ring buffer fed by the existing log points, exposed to
+ the Logs screen.
+ Build the Settings and Logs composables and wire the colour editor to the
+ shell's token store, validating contrast live.
+ Drive the pairing overlay from the same link state as the Dictate chip.

== Acceptance

+ The colour editor refuses a text choice below 4.5:1 and shows the ratio.
+ Logs shows recent events, filters by level and copies.
+ Pairing, forgetting and the first-run overlay work on the Honor.
+ `just android-test` and `just check` are green.


== Outcome

- Commits 4bb1324 (contrast and log helpers), 79e03f0 (Settings and Logs),
  c21422c (docs), b4426c7 (insets).
- `LogBus.kt`: a 400-entry, main-thread-observable ring (`LogLevel`/`LogEntry`/
  `LogRing`) fed by the existing log points and never carrying a bond, an
  address or transcript text; `ui/logs/LogsScreen.kt` filters by level, clears
  and copies.
- `ui/ColorContrast.kt`: pure WCAG maths (`relativeLuminance`, `contrastRatio`,
  a clamped `bestOn`, `passesText` 4.5 and `warnsBoundary` 3.0), with
  `ColorContrastTest` pinning 21:1 black/white, `#767676` = 4.542 (pass) and
  `#777777` = 4.478 (fail); `TokenRulesTest` pins the token role table.
- `ui/settings/{SettingsScreen,Pairing,TokenRules}.kt` and `PairingPrefs` for
  the once-per-install overlay. Platform limitation: Android has no public
  unpair API, so Forget drops the app link and opens the system Bluetooth
  settings (documented in `DictationController.forget`).
- The WAV probe moved off Dictate into Settings → Debug in the same pass, which
  also closes `move-the-debug-wav-probe-off-the-dictate-screen`.
- Host gates green; the Honor install, Pair/Forget and the overlay taps wait on
  the maintainer.


== Non-goals
- Per-app profiles, dictation history or a language picker that does anything.

== Files

- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/java/com/blustroke/app/ui/logs/

== Risks

- The colour editor must not allow a combination the transcript cannot read;
  clamp the derived on-colour rather than trusting the user's pair.
