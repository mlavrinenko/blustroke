#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Finish the dictation screen and pairing help",
  priority: 7,
  tags: ("android", "ui"),
  status: done(2026, 9, 12)[screen and pairing help shipped],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 5]
    + depends-on("dictate-through-a-foreground-service-with-a-toggle.typ"),
)

== AS-IS

- The screen is a probe: Start mic / Start WAV / Stop buttons and a scrolling
  metrics log, with no connection status, no model status and no instructions.


== TO-BE

- One dark, OLED-safe screen with a single Listen toggle, the live text, and a
  status line: engine, model present, link state and bond state.
- Pairing instructions are on the screen: install the dongle, hold its button
  until the LED blinks, then connect here; the app says which step is next.


== Plan

+ Replace the probe controls with the Listen toggle and a status line.
+ Read the transport's connection and bond state and render it, including a
+ "hold the dongle button" prompt while pairing.
+ Show whether the STT model is present and where it belongs, with a clear
+ message when it is missing.
+ Keep the dark theme and add a hidden/debug path to the probe runner so the
+ measurement path survives.


== Acceptance

+ A new user can follow the on-screen steps from a fresh install to typing on
+ the host without reading the repo.
+ The screen is black with light text and does not white-flash.
+ The probe WAV path is still reachable for measurements.


== Outcome

- `MainActivity` is one dark, OLED-safe page: the Listen toggle, the live
  text, a status line (engine / model / link / bond), pairing steps that follow
  the link state, and a missing-model warning with the expected path. The WAV
  probe sits under a Debug control.
- Verified on the Honor: the missing-model message names the right file and
  directory when `tokens.txt` is absent; both APKs build and `just check` is
  green.
- The only unproven step is the full spoken run, which the user completed: text
  arrived in the focused host field.
- Commit ff89245.


== Non-goals

- Model download (separate task).
- A settings screen beyond the status line.


== Files

- android/


== Risks

- The instructions must match the dongle's real button behavior (SW1 held to
  open the pairing window), which is easy to get subtly wrong.
