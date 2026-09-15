#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Recover a lost non-US plan on reconnect",
  priority: 5,
  tags: ("android", "proto"),
  status: done(
    2026,
    9,
    16,
  )[LinkSession flags a planned segment on link loss and the next update backs out the believed strokes and retypes that one segment; three JVM tests pin the backspace and retype counts and the commit boundary; ROADMAP standing risk updated. On-device drop with a non-US profile waits on the maintainer.],
  links: depends-on("switch-host-layouts-between-words.typ"),
)

== AS-IS

The US path self-heals because the dongle holds the shadow and every
full-text snapshot re-diffs. Non-US layouts are planned on the phone and sent
as individual `0x05` key presses; the plan shadow advances optimistically, so
a stroke lost when the link drops is never repeated, and a reconnect
deliberately does not retype the session (ROADMAP standing risk). The host
silently ends up with text that is missing characters.


== TO-BE

On reconnect the app re-plans the one unresolved segment from the last
confirmed boundary: it backspaces the strokes it believes landed and retypes
the segment in the active layout, so a dropped link costs at most one phrase
and never leaves a silent hole. Completed earlier text is never retyped.


== Plan

+ Track a per-segment planned-strokes shadow and the last boundary known
  complete.
+ On link loss mark the segment unresolved instead of only invalidating it;
  on reconnect emit backspaces for the planned strokes, then re-plan the same
  target text.
+ Bound the recovery to the current segment, and skip it if a newer segment
  has begun.
+ JVM tests for a drop after N strokes and mid-chord; force a disconnect on a
  host with a non-US profile and check the final text.
+ Record the behavior in ROADMAP.md's standing risks.


== Acceptance

+ With a non-US profile, dropping the link mid-segment and reconnecting leaves
  the host with the correct text, with no duplicated or missing characters.
+ Earlier completed text is never retyped.
+ The US snapshot path is unchanged.
+ Tests pin both the backspace count and the re-plan.


== Non-goals

- Retrying individual lost frames.
- Healing across more than the current segment.


== Files

- android/app/src/main/java/com/blustroke/app/FrameTransport.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/proto/src/main/kotlin/com/blustroke/proto/Diff.kt
- ROADMAP.md


== Risks

- The phone's belief about what landed can be wrong; every recovery must be
  idempotent or it duplicates text.

