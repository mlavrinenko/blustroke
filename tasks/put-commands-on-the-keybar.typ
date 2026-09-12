#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Put commands on the keybar",
  priority: 4,
  tags: ("android", "ui"),
  status: done(2026, 9, 12)[commands on the keybar verified on the Honor],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + depends-on("run-user-configured-text-commands.typ"),
)

== AS-IS

- A command is reachable only by speaking its trigger. The keybar can hold
  single keys, not command buttons, so a user who configures "Send" cannot tap
  it without saying the phrase.


== TO-BE

- The keybar editor can place a configured command on the bar as a labelled
  button. Tapping it sends the command's steps directly, without the trigger
  text and without dictating anything.


== Plan

+ Extend the keybar item model so an item is either a single chord key or a
+ command reference, and persist both in the existing order list.
+ Render command items as labelled keycaps and send their steps through the
+ same path the spoken trigger uses, so release guarantees are shared.
+ Offer configured commands in the edit mode's add list; removal and reorder
+ work as for keys.


== Acceptance

+ After configuring a "Send" command, the user adds it to the keybar, taps it,
+ and the steps fire on the host; removal and reorder persist.
+ A stale command reference (the command was deleted) is dropped or disabled
+ without breaking the bar.
+ `just check` and `just android-test` are green.


== Outcome

- Commits 98e3a90 (model command keycaps), ae8c87b (send through the link),
  4482f1d (keybar UI), 9f237c1 (docs).
- `Keycap` gained `KeyKind.COMMAND` and `commandId`; the stored list keeps its
  order with an `@command-N` reference (`enter,tab,shift,ctrl,caps,@command-1`),
  and `keybarCatalog` resolves it against the key registry and the live command
  store. `playSteps` is now the single step loop shared by the spoken trigger,
  the service action, the idle screen link and the `sendcommand` probe.
- A stale reference is dropped at load and re-resolved on tap, logging "it was
  deleted" or "it is disabled" instead of sending, so a bar drawn before an
  edit cannot fire a dead command.
- Verified on the Honor: tapping the command cap while idle and while listening
  plays the steps with no text frame and the shadow untouched; removing,
  re-adding and moving the cap survive a force-stop and relaunch. The demo
  command is left on the user's keybar for the spoken test, which remains the
  maintainer's.


== Non-goals

- Inline editing of a command from the keybar; the Settings editor owns that.


== Files

- android/app/src/main/java/com/blustroke/app/ui/keys/
- android/app/src/main/java/com/blustroke/app/ui/settings/


== Risks

- A command reference outliving its command needs a defined fallback, or the
  keybar breaks on a data change; prefer dropping the reference at load time.
