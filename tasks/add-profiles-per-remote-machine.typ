#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add profiles per remote machine",
  priority: 7,
  tags: ("android", "ui"),
  status: done(2026, 9, 13),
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

== Outcome

- A profile is a name, a `Language` (or none), a host layout id and an optional
  model pin. `Profile.kt` carries the pure `ProfileBook` (validate, add, update,
  remove, duplicate, activate, tolerant `encodeProfiles`/`decodeProfiles`) and
  `resolveProfileModel`; `ProfilePrefs` persists the list and the active id, and
  a store with no profiles migrates the legacy `active_model` into a Default
  profile. The resolution rules are JVM-tested (`ProfileBookTest`,
  `LayoutCatalogTest`).
- Settings gained a Profiles section as the list's first row: list, add, edit,
  duplicate, delete and Use, with an inline editor whose language, layout and
  model chips filter each other (plus an Auto model chip). The section states
  that the dongle cannot see the host PC.
- `DictationController.refreshModel` and `DictationService.runSession` both
  resolve through the active profile; switching profiles stops and restarts a
  live session so the recognizer reloads, while a rename, a duplicate or another
  profile's edit leaves dictation alone.
- The host layout travels with the profile. US keeps the dongle-side snapshot
  diff; every other layout plans on the phone with the Kotlin diff engine and
  sends one `0x05` key press per stroke, so no protocol change was needed.
  Russian Iytsuken is the first table (`android/proto/.../Russian.kt`), and the
  WAV probe takes `sample-<tag>.wav` for the profile's language.
- Verified on the Honor (BMH-AN10): two profiles with different layouts and
  models switch and persist across a force-stop; the probe under the Russian
  profile loaded t-one-ru and read `sample-ru.wav` (8.00 s, RTF 0.20, 581 MB
  peak). Typing Russian on a real host is still to verify; it is tracked by
  support-non-us-keyboard-layouts.
- `just android-test`, `just check` and `just fix-check` green.
- Commit 2ac4894.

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
