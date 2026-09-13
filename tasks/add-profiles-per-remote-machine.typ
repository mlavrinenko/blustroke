#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add profiles per remote machine",
  priority: 7,
  tags: ("android", "ui"),
  status: proposed(2026, 9, 13),
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1],
)

== AS-IS

- One global configuration. The host layout is always US English and the model
  is whatever is active; neither can differ between the office PC, the laptop
  and the media box.

== TO-BE

- A profile per remote machine: name, host keyboard layout, language or model,
  and any typing option. The active profile is chosen in Settings and
  remembered across restarts.
- The profile stores one `Language` tag from the catalog's `languages.txt`, and
  the model choice is filtered by the entries whose `LanguageCoverage` supports
  it, so a focused model and a multilingual model are both selectable.
- The app cannot ask the PC who it is — USB HID carries no host identity and
  the dongle only sees the BLE side — so switching is manual. The app may
  remember which profile was last used with a given dongle (its BLE address is
  stable per unit), but the same dongle on a different PC needs a manual pick.

== Plan

+ Model a profile and store the list plus the active id, migrating today's
+ settings into a default profile.
+ Settings screen: list, add, edit, duplicate, delete, and activate.
+ Route the layout and model selection through the active profile.
+ Let a keybar command or a spoken command switch profiles (optional, after the
+ basic switch works), and document the host-identity limitation in the UI.

== Acceptance

+ Two profiles with different layouts and models switch correctly and persist.
+ Dictation follows the active profile without a restart.
+ The limitation (no automatic PC detection) is stated where the user meets it.

== Non-goals

- Syncing profiles between devices.

== Files

- android/app/src/main/java/com/blustroke/app/
- android/README.md

== Risks

- Profiles can become a confusing second settings layer; keep the default
  profile invisible and the switch one tap.
- Keying recall by dongle address is a hint, not identification; never switch
  silently on it.
