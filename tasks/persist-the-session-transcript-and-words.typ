#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Persist the session transcript and words",
  priority: 7,
  tags: ("android", "sessions"),
  status: accepted(2026, 9, 20),
  links: related(
    "record-and-reopen-dictation-sessions.typ",
  )[child of the session storage umbrella],
)

== AS-IS

The transcript text and the word timeline (times and speaker labels) live
on `DictationBus.State` only. Stop clears them, and nothing is written
down, so a stored recording would come back without its transcript.


== TO-BE

Each session's `meta.json` carries the transcript, the word timeline with
its speakers, and the settings snapshot (model, second pass, engine, cap,
export format), updated as the session runs and finalized on Stop; loading
a session restores them onto the bus.


== Plan

+ Serialize a `RecognizedWord` list and the settings snapshot by hand (no
  `org.json` in the module) and test the round-trip with a strict parser.
+ Write the metadata at each endpoint and on Stop from the service.
+ Map a loaded session back into `DictationBus.State` (text, words).


== Acceptance

+ After a session the metadata round-trips the text, every word's times
  and speaker, and the settings.
+ A loaded session's bus state matches the stored one.


== Non-goals

- Migrating old sessions; the first release writes version 1 only.


== Files

- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/SessionStoreTest.kt


== Risks

- A long session's word list grows; write it on Stop and at endpoints
  rather than per word.

