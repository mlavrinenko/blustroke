#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild Settings, Logs and pairing",
  priority: 7,
  tags: ("android", "ui"),
  status: wip(2026, 9, 12)[rebuilding Settings, Logs and pairing],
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

== Non-goals

- Per-app profiles, dictation history or a language picker that does anything.

== Files

- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/java/com/blustroke/app/ui/logs/

== Risks

- The colour editor must not allow a combination the transcript cannot read;
  clamp the derived on-colour rather than trusting the user's pair.
