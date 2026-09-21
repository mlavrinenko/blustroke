#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a Sessions screen",
  priority: 6,
  tags: ("android", "sessions", "ui"),
  status: done(
    2026,
    9,
    21,
  )[Fourth Sessions destination over a pure SessionsState (list, empty, open, rename, delete), with SessionStore.open/rename and the process-scoped SessionCursor: opening seeds the recognizer and appends to the same audio file, and Clear is replaced by New session so stored transcripts stay append-only. Device (Honor): opening session-1790010517443 (31.9 s, 30 words, speakers 1-2) showed its colored transcript (var/screens/session-device-opened.png); Listen appended — same id, samples 510400 to 1028800, words 30 to 56, the old text prefix exactly once. New session mid-listen logged "recorded 69.9s" then a new id and left the old meta byte-identical; a UI rename wrote "Rollover test" and a UI delete removed the row and its directory. Emulator: list, empty and both dialogs captured, and android-screens.sh now walks the four tabs.],
  links: related(
    "record-and-reopen-dictation-sessions.typ",
  )[child of the session storage umbrella],
)

== AS-IS

The bottom bar has three destinations (Dictate, Models, Settings). A
session exists only while listening, and Stop clears the transcript, so
there is no way to see, reopen or continue one.


== TO-BE

A fourth Sessions tab lists the stored sessions (name, date, duration,
engine) and opens one into Dictate. Opening makes it the current session,
so Listen continues it; New session starts a fresh one; an entry can be
renamed and deleted.


== Plan

+ Add `Destination.SESSIONS` with its icon and label in en, ru and zh.
+ Build `SessionsScreen`: the list, the empty state, open, new, rename and
  delete with confirmation.
+ Controller actions for load/continue/new/rename/delete over
  `SessionStore`; loading publishes the stored text and words.
+ Replace the Dictate menu's Clear with New session: sessions are
  append-only, so a fresh one finishes and saves the open recording and
  rolls the live one over instead of emptying the old transcript.
+ Tests for the state transitions (open, new, delete).


== Acceptance

+ A stored session opens with its colored transcript, and Listen appends
  to it.
+ New session starts empty; delete removes the entry and its files.
+ All three locales carry the new strings.


== Non-goals

- Reordering or searching sessions.


== Files

- android/app/src/main/java/com/blustroke/app/ui/Destination.kt
- android/app/src/main/java/com/blustroke/app/ui/AppShell.kt
- android/app/src/main/java/com/blustroke/app/ui/sessions/SessionsScreen.kt (new)
- android/app/src/main/java/com/blustroke/app/ui/sessions/SessionsState.kt (new)
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/SessionJson.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/test/java/com/blustroke/app/ui/sessions/SessionsStateTest.kt (new)
- android/app/src/test/java/com/blustroke/app/SessionStoreTest.kt


== Risks

- Continuation must not duplicate words: the loaded timeline is the base
  the new segment appends to.

