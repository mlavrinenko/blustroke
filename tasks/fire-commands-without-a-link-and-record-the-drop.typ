#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fire commands without a link and record the drop",
  priority: 7,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    24,
  )[landed in 4983bfc; device check pending on the Honor],
  links: depends-on("record-sent-keystrokes-in-the-session-timeline.typ"),
)

== AS-IS

- A fired command is removed from the snapshot so the dongle backspaces the
  trigger, then its steps play through the live link
  (`DictationService.kt:1585`); with no link the play fails with a log line
  while the trigger is already gone.


== TO-BE

- Without a link the command still fires: the trigger is consumed, the steps
  are dropped, and the timeline records a `NO_LINK` event labelled with the
  trigger. Nothing is queued for a later link.


== Plan

+ Write the outcome-selection test first, away from the service
  (`just android test`).
+ Branch the command play on the link: with a link, play as today; without
  one, record `NO_LINK` through the sends child and log.
+ On device, say a trigger with the pill off and check that the transcript
  loses the words and gains the badge (`just device ui`,
  `just android logs`).


== Acceptance

+ With the pill off, a spoken trigger consumes the phrase and adds exactly
  one not-sent event; with the pill on the behavior is unchanged.
+ `just check` is green.


== Compatibility

- A recording-only session loses trigger phrases from its transcript, just
  as a linked session loses them from the host text; the badge explains why.


== Non-goals

- Queuing commands for a later link, and disabling command matching while
  unlinked.


== Files

- android/app/src/main/java/com/blustroke/app/CommandController.kt
- android/app/src/main/java/com/blustroke/app/Commands.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/


== Risks

- Consuming a trigger while recording-only removes words the user may have
  wanted; the design accepts this and shows the event.

