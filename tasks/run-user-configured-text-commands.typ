#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Run user-configured text commands",
  priority: 6,
  tags: ("android", "proto", "ui"),
  status: proposed(2026, 9, 12),
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + depends-on("add-a-clear-button-next-to-listen.typ"),
)

== AS-IS

- The app types recognized text and can send one key or chord at a time from
  the toolbar. There is no way to say a phrase such as "do send now" and have
  the PC receive Ctrl+Enter, so submitting still needs a tap.


== TO-BE

- Settings holds a list of user commands. Each command is a trigger phrase plus
  an ordered sequence of key or chord steps, with optional pauses, and can be
  enabled or disabled.
- While dictating, when the recognized text contains a trigger, the app removes
  the trigger from the text it sends (so the dongle's diff backspaces it) and
  then plays the steps in order in the same session. Example: trigger
  "do send now" plays Ctrl+Enter twice.
- Normal dictation is unchanged when no trigger matches.


== Plan

+ Model a command as trigger text plus an ordered list of steps, where a step
+ is a chord (left-hand modifiers plus an allowlisted key) with an optional
+ delay; persist the list and the enabled flags.
+ Detect triggers in the text the app is about to send: case- and
+ punctuation-insensitive, whole words, longest trigger first, anywhere in the
+ segment.
+ Remove the trigger from the snapshot so the dongle backspaces the typed
+ trigger, wait for that to settle, then send the steps as 0x05 frames, keeping
+ the atomic release and the guarantee that no modifier stays held.
+ Add a Settings screen for the command list with add, edit, delete and enable,
+ and a step editor that picks a key and toggles modifiers.
+ Keep the matcher and the plan (which backspaces, then which steps) pure and
+ unit-tested; verify the end-to-end on the Honor with a trigger typed, removed
+ and the macro fired.


== Acceptance

+ A configured trigger fires its steps on the host, and no trigger text is left
+ behind.
+ A trigger works inside a sentence and is case- and punctuation-insensitive.
+ Dictation without a trigger is unchanged, `just check` and
+ `just android-test` are green, and no modifier is left held after a command.


== Non-goals

- Arbitrary scancodes beyond the allowlist, media keys, or macros that type
  text (dictation already types text).
- Cloud or non-English commands.


== Files

- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/java/com/blustroke/app/
- proto/testdata/vectors.txt (only if a new frame is needed)


== Risks

- The recognizer revises text, so a trigger can be typed, removed and revised;
  detect only on the stable text and make a fired command idempotent.
- The trigger is briefly visible before it is backspaced. Intercepting it
  before it is typed would need buffering and fights streaming.
- A command list widens what a phone can do to the host; stay within the chord
  allowlist and keep commands explicit and user-owned.

== Open questions

- Match anywhere in the sentence, or only at the end of an utterance?
- Steps limited to the allowlisted keys plus Ctrl/Shift/Alt, with pauses?
- Step editor by picking a key, or a record-by-pressing mode?
