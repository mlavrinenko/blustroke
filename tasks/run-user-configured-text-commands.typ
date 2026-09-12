#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Run user-configured text commands",
  priority: 6,
  tags: ("android", "ui"),
  status: done(2026, 9, 12)[commands verified on the reflashed dongle],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + depends-on("add-a-clear-button-next-to-listen.typ")
    + depends-on("define-custom-keys-for-the-keybar.typ"),
)

== AS-IS

- The app types recognized text and can send one key or chord at a time from
  the toolbar. There is no way to say a phrase such as "do send now" and have
  the PC receive Ctrl+Enter, so submitting still needs a tap.


== TO-BE

- Settings holds a list of user commands. Each command is a trigger phrase plus
  an ordered sequence of steps drawn from the key registry, with an optional
  pause per step, and can be enabled or disabled.
- As the transcript grows, the app checks the trailing words for a trigger.
  When the last words match, case- and punctuation-insensitively, it fires at
  once: the trigger is removed from the snapshot so the dongle backspaces it,
  then the steps play in order in the same session. Example: "do send now"
  plays Ctrl+Enter twice.
- Dictation without a trigger is unchanged.


== Decisions

- The match is a suffix over the trailing words, not a search through the
  transcript. No longest-trigger-first and no delay: a delay before firing
  would add friction to near-real-time dictation.
- The trigger is not intercepted, so it appears on the host and is backspaced
  a moment later; the owner accepts that.
- A command fires once per occurrence, and the removed trigger cannot re-fire
  from the same wording.
- Steps are chosen from the key registry (defaults plus user-defined scancodes)
  and support an optional pause. Editing is pick-a-key and toggle-modifiers,
  not record-by-pressing.


== Plan

+ Model a command as trigger text plus ordered steps, each a registry key plus
  an optional pause; persist the list and the enabled flags.
+ Normalize and suffix-match the trailing words on every update; fire on the
  first full match, once per occurrence.
+ Remove the trigger from the snapshot, wait for that write to settle, then
  send the steps as 0x05 frames, keeping the atomic release and the guarantee
  that no modifier stays held.
+ Add the Settings screen: add, edit, delete and enable commands, with a
  pick-a-key step editor and a pause field.
+ Keep the normalizer, the suffix matcher and the plan pure and unit-tested;
  verify the end-to-end on the Honor.


== Acceptance

+ A configured trigger fires immediately when its words are the trailing words
+ of the text, including inside a sentence ("please do send now").
+ The trigger is backspaced before the steps run; no trigger text is left
+ behind, and the command does not fire twice for one occurrence.
+ Steps run from the registry with their pauses, and no modifier stays held.
+ Dictation without a trigger is unchanged; `just check` and `just android-test`
+ are green.


== Outcome

- Commits e3ad520 (pure model), e1b31a5 (dictation path), 9c53aa2 (Settings
  editor), 89b6d30 (docs), 83406ec (sendchord doc fix), f3dcd46 (fire every
  complete occurrence).
- `Commands.kt`: `commandWords` (lowercase letters, digits and apostrophes;
  punctuation dropped), `matchCommand` (trailing whole-word suffix, case- and
  punctuation-insensitive, longer trigger wins, returns the corrected
  snapshot), `CommandState.tick` (fires on a complete trigger, remaps later
  partials so an appended word joins the correction instead of retyping the
  trigger, strips but never re-fires a divergent revision, and re-arms once the
  trailing text no longer ends with the fired trigger so a later occurrence in
  the same segment fires), `planSteps` (resolves registry keys and applies step
  modifiers and pause), `CommandStore` (validation, add/update/remove/enable,
  damaged-store decode). 22 tests in `CommandsTest.kt`.
- Settings -> Commands card: an enable switch, add/edit/delete, the trigger
  field, a registry picker, Ctrl/Shift/Alt chips defaulting to the entry's own
  modifiers, and a pause field; refusals in plain words.
- Verified on the Honor against the reflashed dongle: `--es sendcommand "do send
  now"` logged `sendcommand: command-1`, and evtest on the host showed the typed
  phrase, 11 backspaces, then two atomic Ctrl+Enter press/release pairs. A
  manual keybar F5 tap was accepted by the new firmware, confirming custom keys
  on hardware too. Spoken dictation remains the maintainer's.


== Non-goals

- Cloud or non-English commands, macros that type text (dictation types text),
  and arbitrary scancode entry inside the command editor (that belongs to the
  key registry).


== Files

- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/java/com/blustroke/app/
- android/app/src/test/java/com/blustroke/app/


== Risks

- The recogniser revises text, so the trailing words can change after a match;
  fire once, and let a removed trigger not re-arm from the same words.
- A trigger that is a common phrase will fire when the user is just talking;
  the trigger is user-owned, and the UI should make that plain.
- Backspacing the trigger means the command runs one write after the words were
  typed, so a very short pause between bursts is expected.
