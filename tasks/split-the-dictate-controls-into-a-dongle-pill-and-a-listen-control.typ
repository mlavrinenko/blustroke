#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Split the Dictate controls into a dongle pill and a Listen control",
  priority: 8,
  tags: ("android", "ui"),
  status: done(
    2026,
    9,
    24,
  )[landed in bf93600; pill tap/pair/undo unit-tested, device check pending on the Honor],
  links: depends-on(
    "hold-one-dongle-link-outside-the-dictation-session.typ",
    "pause-and-resume-dictation-inside-one-session.typ",
  ),
)

== AS-IS

- One status chip folds link, firmware and model health into a noun
  (`chipState`, `ui/dictate/DictateState.kt:60`); the Listen button has no
  Pause verb; a keycap tap silently connects the link
  (`sendChordDirect`, `DictationController.kt:1076`); the model gate and the
  mismatch warning show regardless of the link.


== TO-BE

- The controls row is an interactive dongle pill, a Listen control with
  Listen, Pause and Resume verbs, and the overflow. The pill shows off,
  scanning, linked, pair needed and failed: a tap connects, a tap on a lit
  pill disconnects and releases held keys, an unpaired dongle opens the Pair
  card, and a long-press opens the metrics sheet. Old firmware rides the
  pill; model readiness gates Listen only; the mismatch warning needs a
  linked device. A keycap, chord or command keycap tapped with no link toasts
  and logs; nothing auto-connects.


== Plan

+ Split the state mapping into a link pill and a mic control, red tests first
  in `DictateStateTest`, then the composables (`just android test`).
+ Wire the pill to the keeper from the link child: tap connect, tap lit
  disconnect, long-press the sheet, Pair inline on an unpaired dongle.
+ Add the verbs: Listen when idle, Pause while live, Resume after a pause;
  the notification action says Pause.
+ Refuse sends without a link in the screen and keep the controller guard:
  toast plus log, no queue; delete the `connect()` calls in the direct paths
  (`DictationController.kt:1090`).
+ Make Delete last phrase local-first: while listening it drops the phrase
  locally and only a live link also backspaces the host; with no link it
  confirms the host keeps its copy, and while paused the item is disabled
  with a reason.
+ Render every state and check on the phone (`just android screens`,
  `just device ui`).


== Acceptance

+ With the pill off, a keycap, a command keycap and the `sendchord` extra all
  toast and send nothing, and no scan starts.
+ With the pill on, keycaps send immediately with no scan.
+ Listen shows Pause while live and Resume after a pause; a missing model
  disables Listen but not the pill.
+ Delete last phrase works with no link and says the host copy stays; with a
  live link it removes both copies; while paused it is disabled with a reason.
+ `just check` and `just android check` are green.


== Non-goals

- The session line and New.
- Remembering the pill across launches.


== Files

- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateScreen.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/test/java/com/blustroke/app/ui/dictate/


== Risks

- The chip's tap currently opens the metrics sheet; that gesture moves to a
  long-press and every label needs its two translations.

