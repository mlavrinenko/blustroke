#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a Clear button next to Listen",
  priority: 6,
  tags: ("android", "ui"),
  status: wip(2026, 9, 12)[adding the Clear control],
  links: related(
    "redesign-the-phone-app.typ",
  )[follow-up]
    + related("rebuild-the-dictate-screen.typ")[screen],
)

== AS-IS

- There is no way to abandon the current dictation and start fresh: the
  transcript and the dongle shadow reset only when a session starts, so a
  messy utterance has to be lived with or the service restarted.

== TO-BE

- A Clear control in the controls row near Listen clears the app transcript and
  the current segment, sends `ReleaseAll` then `Frame::Reset` so the dongle
  drops its shadow, and leaves the host text alone; the next utterance types as
  if new. While listening, Clear resets and keeps listening.

== Plan

+ Route Clear through the controller or service: drop the current segment,
  clear the displayed transcript, and send `ReleaseAll` + `Reset` over the live
  link (or the screen's own link when the service is idle).
+ Rely on the existing guarantee that a released chord and a `Reset` leave no
  key held, and that a mid-chord disconnect queues `ReleaseAll`.
+ Keep the target at least 48 dp and give it an accessible name.

== Acceptance

+ After Clear, the transcript is empty and the next speech types fresh, without
+ re-typing or backspacing earlier text.
+ No modifier is left held.
+ `just android-test` and `just check` are green.

== Non-goals

- Deleting text already typed on the host. `Reset` clears only the dongle
  shadow, and erasing host text would mean diffing the shadow to empty, which
  can delete the wrong text once the cursor has moved. If that is wanted, it
  deserves its own task and an explicit warning.

== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/
- android/app/src/main/java/com/blustroke/app/DictationController.kt

== Risks

- A user may expect Clear to remove what was already typed; make the actual
  behavior obvious, or say where the text remains.
