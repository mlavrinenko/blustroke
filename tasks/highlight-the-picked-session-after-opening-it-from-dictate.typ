#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Highlight the picked session after opening it from Dictate",
  priority: 5,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    25,
  )[Honor: the pick scrolls into view and lights for ~3 s, fades early on drag, direct open lights nothing; JVM pins the pick; just android screens still renders every destination],
)

== AS-IS

- Tapping the Dictate session line opens the Sessions destination
  (`onOpenSessions`, `ui/AppShell.kt:100`) with no identity passed;
  `SessionsScreen` only marks the current recording with a `Current` badge
  (`ui/sessions/SessionsScreen.kt:110`), so in a long list the session the
  user came from is hard to pick out.


== TO-BE

- Opening Sessions from the Dictate session line carries that session's id;
  the list scrolls the matching row into view and gives it a distinct,
  temporary highlight that fades after a few seconds or on first
  interaction. A direct open of the tab highlights nothing, and the
  `Current` badge is unchanged.


== Plan

+ Pass the picked id through `AppShell` into `SessionsScreen`, and derive
  the highlight window from it with a pure helper plus a timeout
  (`just android test`).
+ Scroll the item into view and paint the highlight on `SessionRow`,
  reusing the design tokens.
+ Clear the pick when the user leaves the tab, so a later return does not
  re-flash an old session.
+ Render the normal and highlighted rows on the device (`just android
  screens`, `just device ui`).


== Acceptance

+ From Dictate, the picked session is scrolled into view and visibly
  highlighted, then returns to normal after a few seconds.
+ A direct open of the Sessions tab highlights no row.
+ `just check`, `just android check` and `just fix-check` are green.


== Non-goals

- Changing the `Current` badge or the row's tap behavior.
- Remembering the highlight across a process restart.


== Files

- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt
- android/app/src/main/java/com/blustroke/app/ui/sessions/SessionsScreen.kt
- android/app/src/test/java/com/blustroke/app/


== Risks

- A fade driven by a coroutine must survive recomposition without
  restarting its timer on every pass.

