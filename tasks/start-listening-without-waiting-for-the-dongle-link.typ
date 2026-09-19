#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Start listening without waiting for the dongle link",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
)

== Repro

With no dongle around, launch `--ez autolisten true` twice on the Honor and
read `adb logcat -s BlustrokeService`: the second run logs `recognizer
reused from memory` a full 15 s after the model line, because `runSession`
calls the blocking `connectLink()` before it takes the warm recognizer. The
scan timeout, not the model, is the wait the user sees.


== AS-IS

`DictationService.runSession` calls `connectLink()` synchronously before
building the recognizer and opening the microphone. `DongleLink.connect()`
blocks until the scan times out (15 s) or fails to connect (15 s more), so
Starting includes the whole dongle hunt even though dictation does not need
the dongle; the transcript cannot start until it ends. The link and the
recognizer are one serial process, not two.


== TO-BE

The link connect runs on its own thread, started once the session's layouts
are current and before the model work, so the recognizer and microphone come
up immediately and the dongle is hunted in parallel. The mic streams and the
transcript fills with or without the dongle; when the link reports Linked,
the existing catch-up send types the current segment, so typing begins the
moment the dongle answers, even mid-utterance. A session epoch stamps every
connect attempt and `onLinkState` ignores a state from a stopped or replaced
session, so a scan that outlives its session cannot publish a stale link.


== Plan

+ Add the session epoch, bump it on start and stop, and guard
  `onLinkState` with it and `listening`.
+ Move `connectLink` to a named link thread started from `runSession`;
  check the epoch after the blocking connect and close a stale link.
+ Rebuild, install and measure with `adb logcat -s BlustrokeService`: the
  reuse line and mic start must lead the scan's failure line.


== Acceptance

+ With no dongle, `mic capture started` follows the recognizer line with no
  15 s gap, on a cold and a warm start.
+ A link that reports Linked mid-session still triggers the catch-up send.
+ A scan that finishes after Stop or a restart publishes no link state.
+ just android-test, just android-check and just check are green.


== Non-goals

- Connecting the dongle lazily on first keystroke: the scan may start
  whenever, so eager is simpler and finds a late dongle sooner.
- Buffering audio for a recognizer that is still loading: the build is
  seconds and dictation has no dongle dependency anyway.


== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt


== Risks

- A stale scan can still hold the radio up to its timeout after Stop; it no
  longer blocks the session or publishes state, and the next start's own
  scan runs on a fresh link.
- `link` is written by the link thread and read by the sender and the forget
  path; it is already `@Volatile`, and the epoch keeps the publish order.


== Outcome

- Commit 0906227 (the link thread), with the outdatty `android-build`
  re-confirmation.
- `startLink(epoch)` hunts the dongle on a `blustroke-link` thread; the model
  build, mic and transcript no longer wait on a scan. A session epoch, bumped
  on start, stop and fail, guards `onLinkState`, and `connectLink` closes a
  link whose epoch ended while the scan ran; `fail` also closes the radio.
- On the Honor with no dongle: cold start logged `recognizer built from disk`
  then `mic capture started` at +2 s with the scan failure at +15 s; the warm
  restart reused the recognizer in 1 ms and started the mic immediately. The
  catch-up send on `Linked` is unchanged. `just android-test`,
  `just android-check`, `just check` and `just fix-check` are green.
