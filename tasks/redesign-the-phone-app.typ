#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Redesign the phone app",
  priority: 4,
  tags: ("android", "design"),
  status: proposed(2026, 9, 12),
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
- Controls: a configurable bar of key actions beyond Enter and Ctrl+Enter
  (Shift, Tab, Caps Lock, ...), with the visible set chosen by the user.
- Status: a compact visual language (dot, pulse) that opens a verbose popup on
  click; raw metrics (RTF, RSS, latency) live in that popup.
- Notification: the persistent foreground notification keeps a Stop action.
- Themes: dark and light ship from day one, and a user can define their own by
  setting each colour in the UI kit. Identity: heart and pulse, keycaps,
  medical; the logo idea is an ECG trace on a keycap.
- Language: English only now; design for future auto-detection and mixed
  languages without shipping any of it.


== Non-goals

- New engines, models or protocol features; those come first.

== Files

- android/

== Risks

- Starting before the features freeze means designing twice.
