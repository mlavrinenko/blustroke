#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a Close action beside New on the session row",
  priority: 6,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    25,
  )[Honor: New/Close confirms, 48 dp icons, live Close saved 23.2 s and stopped the mic; close rules JVM-pinned; screens renders the line],
)

== AS-IS

- The Dictate session line carries one action: the `New` label
  (`SessionLine`, `ui/dictate/DictateScreen.kt:391`). A tap opens the New
  confirm and a one-second hold resets at once; there is no way to end the
  current session without starting a new one, so a finished recording stays
  bound and its transcript stays on screen.


== TO-BE

- The session line carries two icon actions, each with a content
  description: **New session** (unchanged: save the open recording, reset
  the recognizer and keep dictating into a fresh recording) and **Close
  session** (save the open recording, clear the transcript, words, sends and
  session line from the screen, and drop the recording binding). Close
  leaves the dongle link alone and stops the mic only when it was live, so
  closing a paused or idle session is safe.
- Each action confirms before it discards, matching the New confirm already
  there.


== Plan

+ Extract the close rule into a pure predicate (when Close is offered and
  what it clears) and pin it with a JVM test (`just android test`).
+ Add `closeSession()` to the controller and service: settle and save the
  open recording, release the binding, then clear the bus to cold; stop
  listening first when live.
+ Replace the `New` text with two icon buttons on `SessionLine`, each with a
  content description, a confirm and a 48 dp touch target.
+ Add the strings in `values/`, `values-ru/` and `values-zh-rCN/`.
+ Render the cold, paused and live states and pass on the device
  (`just android screens`, `just device ui`).


== Acceptance

+ With a session on screen, New saves and continues into a fresh recording;
  Close saves, clears the screen to cold and drops the binding.
+ Both actions are icons with a content description and a confirm; neither
  touches the link.
+ `just check`, `just android check` and `just fix-check` are green.


== Non-goals

- Changing the Sessions tab's own New session / Delete all controls.
- An undo for Close or a reopen affordance on the Dictate screen.


== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/app/src/test/java/com/blustroke/app/


== Risks

- Closing while the sender or worker is live must not truncate or duplicate
  the recording: settle the writer before the bus clears.
- Icons without labels need content descriptions, or accessibility regresses.

