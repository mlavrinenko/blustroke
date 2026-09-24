#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Give the Dictate screen an explicit session line",
  priority: 7,
  tags: ("android", "ui", "sessions"),
  status: done(
    2026,
    9,
    24,
  )[landed in 2de45bf; device render check pending on the Honor],
  links: depends-on("pause-and-resume-dictation-inside-one-session.typ"),
)

== AS-IS

- Session control is New session inside the overflow, and the current session
  has no visible identity or age; once pause keeps a session alive, nothing
  on screen says which session will resume.


== TO-BE

- A thin session line directly over the controls row: a dot (filled while
  listening, hollow while paused), the session identity and its age, and New.
  Tapping the line opens Sessions; New asks on tap and resets immediately on
  a one-second hold; New leaves the overflow menu.


== Plan

+ Publish the current session id, name and started millis on
  `DictationBus.State` (or read them from the session cursor and the store)
  and pin the label and age mapping in red unit tests (`just android test`).
+ Build the line as its own composable directly over the controls row; hide
  it until a session exists.
+ Implement New as a tap plus a timed hold (1000 ms through `pointerInput`):
  the tap opens a confirm dialog, the hold skips it, both call
  `controller.newSession()`.
+ Remove New session from the overflow; render and check on device
  (`just android screens`, `just device ui`).


== Acceptance

+ With no session the line is absent; after the first word or send it shows
  listening or paused and an age that advances while paused.
+ Tapping the line opens Sessions; New confirms on tap and resets on a hold;
  the overflow has no New.
+ `just check` and `just android check` are green.


== Non-goals

- Renaming, deleting and opening from Dictate; the Sessions screen keeps
  that.


== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/test/java/com/blustroke/app/ui/dictate/


== Risks

- The 1000 ms hold needs a custom gesture; a missed cancel must not reset the
  session by accident.

