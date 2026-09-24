#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Separate the dongle link from listening",
  priority: 8,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    24,
  )[Honor-verified: pill off/on × mic off/on, one session across pause/link, sends badges with word-only copy, unlinked commands drop and record],
  links: related(
    "hold-one-dongle-link-outside-the-dictation-session.typ",
  )[children]
    + related("pause-and-resume-dictation-inside-one-session.typ")[children]
    + related(
      "split-the-dictate-controls-into-a-dongle-pill-and-a-listen-control.typ",
    )[children]
    + related("give-the-dictate-screen-an-explicit-session-line.typ")[children]
    + related("record-sent-keystrokes-in-the-session-timeline.typ")[children]
    + related("draw-sends-into-the-transcript-timeline.typ")[children]
    + related("fire-commands-without-a-link-and-record-the-drop.typ")[children]
    + related("document-and-verify-the-split-controls.typ")[children],
)

== AS-IS

- The Dictate screen merges the dongle link and the mic session. Listen
  starts a `microphone` foreground service that owns the mic, the recognizer
  and the BLE link; Stop closes the link and clears the screen; one status
  chip folds link, firmware and model health into a noun; a keycap send
  silently connects on demand (`DictationController.kt:1090`); nothing
  records what was sent.
- A user who only wants the dongle's keys as a remote, or only wants a
  recording, gets a screen that reads as if both were one feature.


== TO-BE

- Two explicit, independent controls: a dongle pill that connects and
  disconnects the link, and a Listen control that starts and pauses the mic.
  Neither starts, ends or resets a session, and neither changes the other.
- One session spans listen, pause, unlink and re-link. It materializes on the
  first recognized word or sent key and ends only on New. The transcript is
  the session timeline: recognized words and sent keystrokes are stored
  separately (`words`, `sends`) and interleaved only in the view.
- Cold start: both controls off; nothing auto-connects, auto-listens or
  spools; a send with no link is refused, not queued.

== Decisions

- Dongle pill: cold off; a tap scans and connects; a tap on a lit pill
  disconnects and releases held keys; an unpaired dongle opens the Pair
  card; old firmware rides the pill; a long-press opens the metrics sheet
  (Reconnect, bond, firmware), which the chip's tap no longer does.
- Listen: the verb is Listen while idle, Pause while live and Resume after a
  pause; pause releases the mic and the held keys, keeps the link, the
  transcript, the words, the sends and the session binding, and drops the
  notification; `ListenVerb.PAUSED` becomes the resume verb and the
  notification action says Pause.
- No modes and no session marks: typed and untyped speech share one session
  and one transcript, and nothing records which was which.
- Session line directly over the controls: a filled dot while listening, a
  hollow one while paused, the identity and age, a tap to Sessions, and New
  as the only reset; New asks on a tap and resets immediately on a
  one-second hold; New leaves the overflow.
- Sends: `SendEvent(at, label, outcome)` with SENT, FAILED and NO_LINK; `at`
  is the words' session clock, frozen while paused, with array order as the
  tiebreak; meta version 2 adds `sends` and version 1 stays readable; a
  session materializes on the first send even with no audio.
- Refusal: a keycap, a chord or a command keycap tapped with no link toasts
  and logs; the connect-on-send paths are deleted; nothing queues.
- Commands without a link: the trigger still matches and is consumed, the
  steps are dropped, and the timeline records the trigger as not sent.
- Model readiness gates Listen only; old firmware and the mismatch warning
  follow the link.
- Permissions follow the control: the pill requests Bluetooth, Listen
  requests the mic and notifications.
- Link-on never types backwards: a segment that began while the link was down
  stays transcript-only even if an explicit link-on lands inside it, and
  typing starts with the next segment. A drop-and-return still resends a
  segment that was already typing, because that is a lost frame, not a policy.
- Delete last phrase is local-first: while listening it always drops the
  phrase locally and only a live link also backspaces the host; with no link
  it says the host keeps its copy when one may exist; while paused it is
  disabled with a reason.


== Plan

+ Land the children in dependency order, one WIP at a time; this umbrella
  carries the decisions and the order, and ROADMAP.md stays the durable map.
+ Close each child against its Acceptance; reopen this one only if a decision
  here changes.


== Acceptance

+ All four combinations work explicitly, pill off and on times mic off and
  on, and neither control changes the other.
+ A session started without a link and continued after one is the same
  session with one timeline; pause and resume add to the same recording.
+ A keycap or command without a link never sends and never queues; a fired
  command without a link appears as a not-sent event.
+ `just check`, `just android check` and `just fix-check` are green, and the
  milestone is verified on the Honor.
+ Every child is done or carries a recorded reason it was dropped, and
  `mt graph` shows them under this umbrella.


== Non-goals

- Remembered switches, auto-connect or auto-listen preferences (later).
- Changing the Sessions screen, the model catalog, the firmware or the proto.
- Typing a stored transcript into a host after the fact.


== Files

- tasks/
- android/app/src/main/java/com/blustroke/app/
- android/README.md
- docs/android-sessions.md


== Risks

- Link ownership moves out of the service; a wrong handoff reintroduces the
  scan or leaks a callback.
- Pause touches the session recording and the resume carry; a mistake
  duplicates or truncates audio.
- Interleaving sends must stay a view concern, or the stored text drifts from
  the wire.

