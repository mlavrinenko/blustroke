#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a delete-all to the Sessions screen",
  priority: 5,
  tags: ("android", "sessions"),
  status: done(
    2026,
    9,
    22,
  )[Delete all sits beside New session in the Sessions header, clears every session directory behind a count-naming confirm and drops SessionCursor and the bus transcript, so the next Listen records fresh; it is refused while live. SessionStore.clear() and SessionsState.cleared() are pinned by JVM tests; docs/android-sessions.md, android/README.md and CHANGELOG.md updated.],
  links: related(
    "record-and-reopen-dictation-sessions.typ",
  )[the retention the umbrella left out],
)

== AS-IS

Retention is user-managed: Settings -> Sessions has only the keep-recordings
switch, and the Sessions tab deletes one session at a time from its row menu.
Clearing the phone's recordings means opening each row's menu in turn.


== TO-BE

A **Delete all** control sits beside **New session** in the Sessions tab
header, behind a confirm that names how many recordings leave. It removes
every session directory and drops the current binding, so the next Listen
records fresh. It is refused while a live session is recording, like the
other session actions.


== Plan

+ Add `SessionStore.clear()` and a controller action that deletes every
  session directory, clears `SessionCursor` and empties the bus transcript.
+ Add a secondary Delete all text button beside New session, disabled while
  live, opening a confirm dialog that names the count; strings in en, ru, zh.
+ Test the store clear and the `SessionsState` transition on the JVM.
+ Update docs/android-sessions.md, android/README.md and CHANGELOG.md.


== Acceptance

+ With N sessions recorded, Delete all leaves none and the store lists empty;
  the current binding is dropped and the next Listen records a fresh session.
+ The action does nothing while a live session is recording.
+ privacy and secrets gates green; android/README.md and the sessions page
  mention the control.


== Non-goals

- Automatic retention or a size cap.
- Deleting models, hotwords or any non-session file.


== Files

- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ui/sessions/SessionsScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/sessions/SessionsState.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/test/java/com/blustroke/app/SessionStoreTest.kt
- docs/android-sessions.md
- android/README.md
- CHANGELOG.md


== Risks

- Destructive: the confirm must name the count and never be the default action.
- A live recording must not be deleted out from under the service.

