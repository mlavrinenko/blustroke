#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Fix typing with a non-US profile",
  priority: 7,
  tags: ("android",),
  status: done(2026, 9, 13),
  links: related(
    "fix-the-session-restart-when-a-profile-switches.typ",
  )[both surfaced on one profile switch],
)

== AS-IS

A non-US profile plans its strokes on the phone, but the service builds its
LinkSession lazily in `ensureSession()`, and the BLE link can report Linked
while the worker is still before the line that sets `layout`. The session
then captures the previous layout and keeps it for the whole run: under a
Russian profile the app sends Text snapshots, the dongle plans them with its
US table, refuses every Cyrillic character and types nothing.


== TO-BE

The session's layout always matches the active profile. The service resolves
the profile before it connects the link, and a session built with a stale
layout is rebuilt when the layout changes, so a profile switch changes what
is typed without a restart. Verified by dictating Russian through the dongle.


== Plan

+ Resolve the profile and the layout at the top of `runSession()`, before
+ `connectLink()`, with a log line naming the layout.
+ Remember the layout a LinkSession was built with and rebuild it in
+ `ensureSession()` when the current layout differs.
+ Device check: dictate RU under an RU profile and EN under the default one.


== Acceptance

+ Russian dictated under the Russian profile reaches the host as keystrokes.
+ Switching profiles changes the typed layout without an app restart.
+ English still types under the US default profile.


== Outcome

- The service resolves the active profile and its layout before
  `connectLink()`, and a `LinkSession` built with a stale layout is rebuilt
  when the layout changes (bb087c7).
- Verified on the host: with the Russian layout active, dictating under the
  Russian profile types Russian, and English still types under the US
  profile. User-confirmed on 2026-09-13.

== Non-goals

- none

== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/FrameTransport.kt


== Risks

- The host must have the matching keyboard layout active; the app cannot see
- which layout the PC is using.


== Progress

- Root cause: the service builds its `LinkSession` lazily from the link
  callback, which fires while the worker is still before the layout
  assignment, so the session keeps the previous table. Under the Russian
  profile the app sent text snapshots, the dongle planned them with its US
  table and refused every Cyrillic character.
- Fix: resolve the profile and layout before connecting, and rebuild the
  session in `ensureSession()` when the layout differs (bb087c7).
- Host retest pending: dictate Russian under the Russian profile on a PC with
  the RU layout active.
