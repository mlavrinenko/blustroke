#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Move the debug WAV probe off the Dictate screen",
  priority: 4,
  tags: ("android", "ui"),
  status: done(2026, 9, 12)[probe moved to Settings Debug],
  links: related(
    "redesign-the-phone-app.typ",
  )[follow-up]
    + related("rebuild-the-dictate-screen.typ")[screen],
)

== AS-IS

- The Dictate screen spends a whole row on a "Run WAV probe" control. It is a
  development aid, not a user action, and it competes with the transcript for
  space.

== TO-BE

- The Dictate screen has no debug row. The WAV probe lives under Settings in a
  Debug section (or a collapsed developer area), out of the way of a normal
  user, and stays reachable from adb for tests.

== Plan

+ Move the control into Settings behind a Debug heading, keeping its behavior
+ and its intent extras.
+ Leave a short note in `android/README.md` on where it moved.

== Acceptance

+ Nothing on the Dictate screen runs the WAV probe.
+ The probe still runs from its new home and from adb.
+ `just android-test` and `just check` are green.


== Outcome

- Delivered with the Settings work (`79e03f0`): the control is gone from
  `DictateScreen` and lives in the Settings Debug card ("Run WAV probe" →
  `controller.startWav()`), with its behavior and intent extras intact.
- `just android-test` and `just check` are green; the on-device run waits on
  the maintainer's install tap.


== Non-goals
- Removing the probe or changing how it measures.

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/
- android/app/src/main/java/com/blustroke/app/ui/settings/

== Risks

- A hidden debug section is still shipped to users; keep it plainly a debug
  tool rather than a normal setting.
