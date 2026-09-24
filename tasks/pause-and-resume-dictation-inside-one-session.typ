#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Pause and resume dictation inside one session",
  priority: 8,
  tags: ("android", "sessions"),
  status: done(
    2026,
    9,
    24,
  )[landed in 9e2cec1; device pause/resume check pending on the Honor],
  links: depends-on("hold-one-dongle-link-outside-the-dictation-session.typ"),
)

== AS-IS

- Stop ends the session: `stopListening()` closes the link and clears the bus
  text, words and link (`DictationService.kt:420`), so the screen looks reset
  until Listen is pressed again and `resumeCarry` re-seeds from the stored
  meta (`DictationService.kt:367`).
- The toggle reads Listen and Listening, so stopping reads as an end, not a
  pause, and a session's on-screen life depends on the service being alive.


== TO-BE

- Listen starts, Pause releases the mic and the held keys, keeps the link,
  the transcript, the words, the sends and the session binding on screen, and
  removes the notification. Resume continues the same recording (append) on
  the same clock; only New resets.


== Plan

+ Add the pause path: stop the worker and the audio, save the meta, publish
  `Phase.IDLE` without clearing text, words, sends or link
  (`DictationService.kt:374`); unit-test the bus merge if it is pure
  (`just android test`).
+ Seed resume from the live bus first and the stored meta second
  (`resumeCarry`, `DictationService.kt:367`), so the on-screen timeline
  survives exactly.
+ Rename the toggle and the intents: `toggleListen`, the stop action becomes
  pause, the notification action, and the strings in `values/`, `values-ru/`
  and `values-zh-rCN/`.
+ Device check: pause, resume, pause, resume; one session directory, a
  growing `audio.pcm`, an intact transcript (`just android sessions`,
  `just android logs`).


== Acceptance

+ Pause leaves the transcript, the words and the link on screen; Resume
  appends to the same session and no second directory appears.
+ A pause during Starting settles cleanly.
+ `just check` is green.


== Compatibility

- Stored sessions keep their layout; a session now spans pauses, so its wall
  age can exceed its audio; `docs/android-sessions.md` is updated in the
  docs child.


== Non-goals

- The session line and the New control (their own child).
- Remembering the paused state across a process death.


== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationBus.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/test/java/com/blustroke/app/


== Risks

- The service destroys itself on pause: the recording must close without
  truncation and reopen for append, and `WarmModels` must still hold the
  recognizer.

