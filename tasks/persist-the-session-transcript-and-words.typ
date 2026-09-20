#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Persist the session transcript and words",
  priority: 7,
  tags: ("android", "sessions"),
  status: wip(2026, 9, 21),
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
  `org.json` in the module) and test the round-trip with a strict parser:
  `SessionJson.encode`/`decode`, version 1, malformed input refused.
+ Write the metadata at each endpoint, after a label pass, on Clear and on
  Stop from the service, through a synchronized `SessionWriter.record`.
+ Map a loaded session back into `DictationBus.State` (text, words) with the
  service's `ACTION_OPEN_SESSION` arm.


== Acceptance

+ After a session the metadata round-trips the text, every word's times
  and speaker, and the settings.
+ A loaded session's bus state matches the stored one; the service arm is
  in place, and the Sessions screen task (its only caller) verifies it on
  the device, because the service is not exported and cannot be driven by
  adb.


== Non-goals

- Migrating old sessions; the first release writes version 1 only. A meta
  without a version is read as version 1, so the sessions recorded by the
  previous build still list.


== Files

- android/app/src/main/java/com/blustroke/app/SessionJson.kt
- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/SessionStoreTest.kt
- scripts/android-sessions.sh


== Risks

- A long session's word list grows; write it on Stop and at endpoints
  rather than per word.

