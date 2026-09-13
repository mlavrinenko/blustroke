#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add global pre- and post-words to commands",
  priority: 6,
  tags: ("android", "ui"),
  status: wip(
    2026,
    9,
    13,
  )[started: extend the command model, codec, matcher and editor with global pre/post words],
  links: related(
    "run-user-configured-text-commands.typ",
  )[wraps the existing trigger matcher],
)

== AS-IS

- A command is a trigger phrase plus ordered key steps. `matchCommand`
  (`Commands.kt:91`) suffix-matches the lowercased trigger words against the
  trailing words of the transcript, the longest trigger wins, and
  `CommandState.tick` removes the matched words from the snapshot before the
  steps play. Each command stands alone: there is no shared word a user can
  require around every command.
- Settings shows only per-command trigger and step editing
  (`ui/settings/CommandsSection.kt`), and the store persists one record per
  command, `id, trigger, enabled, steps` (`encodeCommands`, `Commands.kt`).


== TO-BE

- Two optional global words live with the command list: a pre-word and a
  post-word, both empty by default. When a word is set, every enabled command
  that uses that side accepts the phrase `pre trigger post`; the whole phrase
  is removed from the snapshot before the steps play. Matching stays case- and
  punctuation-insensitive, whole-word, trailing-suffix, longest effective
  phrase first.
- Each command independently opts out of the pre-word or the post-word, both
  defaulting to using the global word. An opted-out word is not part of that
  command's phrase: it is neither required nor consumed, exactly as any other
  surrounding word behaves today.
- An empty global word disables that side for every command; the per-command
  flags stay stored and inert. No default words ship.
- Stored commands survive the upgrade: today's records load with both sides
  requiring the global word, and the two words persist beside them.
- Two commands with the same trigger words stay mutually exclusive regardless
  of their opt-outs; no new disambiguation rule is added.


== Plan

+ Extend the pure model: `Command` gains the two opt-out flags, the store
  gains the two words, and `matchCommand` returns the matched effective words
  so `CommandState.tick` anchors on and removes exactly those.
+ Validate the words (trim, refuse control characters and a non-empty value
  with no word characters) and keep `DUPLICATE_TRIGGER` keyed on the trigger.
+ Extend the codec: encode the flags, decode the old record shape with both
  flags on, and pin both shapes in tests.
+ Thread one store through `DictationService` and the `sendcommand` probe;
  with both words empty the behaviour must be unchanged.
+ Settings: the two global fields with a plain note, and two opt-out switches
  in the command editor with the existing-style refusals.
+ Add the `CommandsTest.kt` cases (wrapped, per-side opt-out, empty side,
  longest phrase, revision, legacy decode) and run `just android-test`.
+ With the dongle, check `bro do send now please` fires and the whole phrase
  is backspaced, and the unwrapped phrase does not fire.


== Acceptance

+ With `bro` as pre-word and `please` as post-word, an unchanged command fires
  only on the trigger wrapped by both; the whole phrase is absent from the
  host text and the steps run once.
+ A command opted out of the pre-word fires without it, one opted out of the
  post-word fires without it, and the two opt-outs are independent; with both
  words unset, matching is today's.
+ Saying the opted-out word around the trigger behaves like any other
  surrounding word: before the trigger it stays typed, after it no match.
+ Commands stored by the previous build load with both global words required
  and none are dropped; damaged data still falls back to what it can trust.
+ `just android-test`, `just check` and the on-device probe are green.


== Non-goals

- More than one global pair or per-command custom words.
- Shipping any default words.
- Changing keybar-tapped command playback, which never reads the transcript.


== Files

- android/app/src/main/java/com/blustroke/app/Commands.kt
- android/app/src/main/java/com/blustroke/app/CommandController.kt
- android/app/src/main/java/com/blustroke/app/CommandPrefs.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/CommandsSection.kt
- android/app/src/test/java/com/blustroke/app/CommandsTest.kt
- android/README.md


== Risks

- The recognizer can revise or drop a trailing post-word, so a wrapped command
  may fire late or not at all; the words are user-owned, as triggers are.
- Legacy decode must default both flags to on; a wrong default silently
  changes matching after the upgrade. Pin the old shape in a test.
- The anchor must be the full effective phrase, not the bare trigger, or a
  revised occurrence can re-fire.
- A common global word fires commands mid-dictation; empty defaults keep the
  feature opt-in.


== Progress

2026-09-13: model, codec, matcher, editor and tests landed; `just android-test`
(42 `CommandsTest` cases) and `just check` are green. The on-device probe is
the one open acceptance item: the attached Honor has Bluetooth off (shell
`svc bluetooth enable` is killed) and this host holds the dongle's single
bond, so the phone cannot reach the dongle without a physical SW1 re-pair.
The app is installed and `shared_prefs` is seeded with `pre=bro`, `post=please`
and a `do send now` command; once Bluetooth is on and the phone is paired, run
`adb shell am start -n com.blustroke.app/.MainActivity --es sendcommand
"bro do send now please"` and check the `BlustrokeProbe` log reports
`command-1`, with `do send now please` alone reporting `no match`.

