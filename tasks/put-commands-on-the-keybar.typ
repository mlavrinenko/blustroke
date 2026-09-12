#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Put commands on the keybar",
  priority: 4,
  tags: ("android", "ui"),
  status: wip(2026, 9, 12)[adding command buttons to the keybar],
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


== Non-goals

- Inline editing of a command from the keybar; the Settings editor owns that.


== Files

- android/app/src/main/java/com/blustroke/app/ui/keys/
- android/app/src/main/java/com/blustroke/app/ui/settings/


== Risks

- A command reference outliving its command needs a defined fallback, or the
  keybar breaks on a data change; prefer dropping the reference at load time.
