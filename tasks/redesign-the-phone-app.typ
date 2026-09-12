#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Redesign the phone app",
  priority: 4,
  tags: ("android", "design"),
  status: done(
    2026,
    9,
    12,
  )[design frozen; implementation split into five tasks],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[milestone],
)

== AS-IS

- The current screen is a functional, temporary probe-grade UI: one page with a
  toggle, live text, a status line and debug controls. The maintainer has
  called it a temporary solution, not the product's design.

== TO-BE

- A designed product: a clear main dictation surface, a settings and model
  screen, pairing guidance and a look worth shipping. This is a milestone to
  discuss with the maintainer once all the features are in.

== Plan

+ Start only after the feature tasks are closed.
+ Discuss the design with the maintainer before writing code.
+ Break it into its own tasks (screens, navigation, visual language) once
+ agreed.

== Acceptance
+ A design agreed with the maintainer and implemented across the app's screens.


== Decisions (2026-09-12)

- Prototype: one self-contained `index.html` that fakes every state, kept
  uncommitted and gitignored under `var/prototype/`; deleted once the design
  lands in the app.
- Screens: a Dictate main screen plus Models and Settings from a bottom bar,
  with Pairing as an onboarding step and a link from Dictate.
- Dictate: the full transcript is visible and scrolls, with a small
  always-present Listen control and a copy button beside it; the transcript is
  not editable, corrections remain the dongle's job.
- Controls: a configurable bar of key actions, default Enter, Tab, Shift,
  Ctrl and Caps Lock, with the visible set chosen by the user. There is no
  combined Ctrl+Enter button: Ctrl and Shift latch (one shot, double tap to
  lock) and combine with the next key into one `0x05` chord, while Caps Lock is
  a host toggle with a durable badge, not a local latch.
- Logs: Settings opens a simple full-screen app log (recent link, service,
  frame and download events) with a copy action, for debugging on the phone.
- Status: a compact visual language (dot, pulse) that opens a verbose popup on
  click; raw metrics (RTF, RSS, latency) live in that popup.
- Notification: the persistent foreground notification keeps a Stop action.
- Themes: dark and light ship from day one, and a user can define their own by
  setting each colour in the UI kit. Identity: heart and pulse, keycaps,
  medical. Primary is the cool pulse teal `#5BD8C7` in dark and `#00695F` in
  light, and the logo is the pulse trace used as the keycap legend.
- Language: English only now; design for future auto-detection and mixed
  languages without shipping any of it.


== Design rules (from the platform research)

- Every interactive target is at least 48x48 dp with 8 dp gaps, and the
  primary controls sit in the bottom third.
- Three destinations means a bottom navigation bar, not tabs.
- The verbose status is a modal bottom sheet capped at half the height and
  scrollable inside.
- The transcript pins to the bottom only while the user is already there, and
  offers a jump-to-latest control otherwise.
- Text contrast is 4.5:1 and non-text UI 3:1; status never relies on colour
  alone, and any colour the user sets is validated live with a derived
  on-colour.


== Outcome

- Design settled 2026-09-12 with an interactive prototype at
  `var/prototype/index.html` (single file, gitignored, throw-away). The
  Decisions and Design rules above are the frozen spec; the prototype is
  deleted once the app matches.
- Implementation is split into five tasks: stand up the Compose shell and
  design tokens, rebuild the Dictate screen, rebuild the keycap toolbar,
  rebuild the Models screen, and rebuild Settings, Logs and pairing.
- Framework decision delegated to the shell task: Compose preferred, with
  Views plus Material Components as the documented fallback if AGP 9.4's
  built-in Kotlin cannot attach the Compose compiler plugin.


== Non-goals

- New engines, models or protocol features; those come first.

== Files

- android/

== Risks

- Starting before the features freeze means designing twice.
