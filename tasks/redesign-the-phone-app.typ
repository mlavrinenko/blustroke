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

== Non-goals

- New engines, models or protocol features; those come first.

== Files

- android/

== Risks

- Starting before the features freeze means designing twice.
