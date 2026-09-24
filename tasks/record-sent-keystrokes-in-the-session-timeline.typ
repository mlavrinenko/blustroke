#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Record sent keystrokes in the session timeline",
  priority: 8,
  tags: ("android", "sessions"),
  status: done(
    2026,
    9,
    24,
  )[landed in cc63d4d; device check pending on the Honor],
  links: depends-on("pause-and-resume-dictation-inside-one-session.typ"),
)

== AS-IS

- Keycap chords, command keycaps and fired commands leave no trace: the
  session meta holds text, words and settings only (`SessionJson.kt`), and
  the controller can send while the service is down without any store write.


== TO-BE

- Every send is a `SendEvent(at, label, outcome)` with outcome SENT, FAILED
  or NO_LINK. The bus carries the live list; meta version 2 carries a
  separate `sends` array; the controller appends while the service is down,
  the service while it listens; `at` is the words' session clock, frozen on
  pause, with array order as the tiebreak. A session materializes on the
  first send even with no audio.


== Plan

+ Define the event, the outcome enum and the stamping rule; write the clock
  and ordering test first (`just android test`).
+ Add `sends` and the frozen `sessionSeconds` to `DictationBus.State`;
  publish the clock from the service and keep it at pause
  (`just android test`).
+ Append on every send path: the service sender, the controller's direct
  chords and commands, and the command play; one writer per phase.
+ Extend `SessionJson` to version 2 with `sends`; keep version 1 decoding
  with an empty list; pin the round-trip and v1 compatibility.
+ Let a sends-only session exist: `SessionStore` and the row tolerate a
  missing or empty `audio.pcm`; on device, send chords with Listen off and
  read the store (`just android sessions`).


== Acceptance

+ A keycap send with Listen off lands in the open session and survives a
  process restart.
+ Meta version 2 parses with words and sends separate; a version 1 session
  still opens.
+ `just check` and `just android check` are green.


== Compatibility

- Meta version 2: version 1 files stay readable and are rewritten as 2 on
  the next save; existing recordings keep working.


== Non-goals

- Rendering the events (its own child) and exporting them (copies stay
  word-only).


== Files

- android/app/src/main/java/com/blustroke/app/SessionJson.kt
- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/test/java/com/blustroke/app/


== Risks

- Two writers, the controller while paused and the service while listening:
  the meta write must stay atomic and single-writer per phase.

