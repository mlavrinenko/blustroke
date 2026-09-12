#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Define custom keys for the keybar",
  priority: 6,
  tags: ("android", "proto", "ui"),
  status: done(2026, 9, 12)[key registry landed and verified on the Honor],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6],
)

== AS-IS

- The set of keys a chord may carry is a compile-time allowlist duplicated in
  `proto/src/layout.rs` and the Kotlin `Layout.kt`; the firmware rejects any
  other usage ID. The keybar editor can only offer those keys, so a user cannot
  wire a key the defaults do not cover.


== TO-BE

- A user-editable key registry: the defaults plus entries with a label, a HID
  usage ID and left-hand modifiers. Settings manages the registry, the keybar's
  add list offers every entry, and a custom entry sends like any other chord.
- The shared protocol accepts any structurally valid key (usage ID 0x01-0xFF,
  left modifier bits only); the app is what keeps the user inside their own
  registry. The owner explicitly accepts the wider key surface this opens.


== Plan

+ Relax the proto chord key check to structural validity (non-zero usage ID,
  left-hand modifier bits only) while keeping the payload-length rule; mirror in
  Kotlin. Keep the named default list so the editor can group the defaults.
+ Replace the hardcoded keybar add list with the registry, persisted next to
  the keybar order.
+ Add Settings -> Keys: add, edit (label, usage ID, modifiers), delete, with
  duplicate handling; reject an empty label and usage 0x00; keep 0xE0-0xE7
  (modifier usages) out.
+ Add a golden vector for an off-default scancode and note the reflash: the
  flashed image still rejects it.


== Acceptance

+ A user-added key (for example F5, usage 0x3E) appears in the keybar editor,
+ can be added, and tapping it sends the chord so the host receives F5.
+ The default keys still work; a malformed chord (wrong length, a right-hand
+ modifier bit) is still rejected.
+ `just check`, `just android-test` and `just firmware-release` are green, and
+ the Outcome states that a reflash is required.


== Outcome

- Commits 3a5c348 (proto range), c21a633 (registry), 848caee (Settings),
  02c4441 (keybar), 8afc426 (docs).
- Both codecs accept usage `0x01..=0xFF` except `0xE0..=0xE7`, keep the
  left-hand modifier mask `0x07` and the exact 2-byte payload; the 14 named
  defaults remain for grouping. Golden vector `chord 00 3e 030005003e` (F5),
  with malformed vectors still failing.
- `KeyRegistry` + `KeyRegistryPrefs` + `KeyRegistryController` (17 tests) reject
  blank labels, usage 0x00, modifier usages and right-hand modifier bits, and
  drop a damaged store. The send path validates against the registry, so the
  app stays the only writer; no firmware gate was added.
- Verified on the Honor: Setting -> Keys added `F5 · usage 0x3E`, the keybar
  editor offered `+ F5`, tapping logged `send: F5`, and it survived a restart.
  The dongle still runs the old image, so the frame was dropped and host F5 is
  unverified.
- Reflash required: `just flash` before any off-default usage is accepted on
  hardware.


== Non-goals

- Consumer/media pages, multi-step macros (that is the commands task), and
  capturing keys from the host.
- Right-hand modifiers; the left-hand rule stays.


== Files

- proto/src/layout.rs
- proto/testdata/vectors.txt
- android/proto/src/main/kotlin/com/blustroke/proto/Layout.kt
- android/app/src/main/java/com/blustroke/app/ui/keys/
- android/app/src/main/java/com/blustroke/app/ui/settings/


== Risks

- Arbitrary usage IDs widen what a phone can inject into the host. The registry
  is explicit and user-owned, and the app remains the only writer.
- Some usage IDs are reserved; a key that does nothing is better than a crash,
  so validate the byte range and let the host ignore the rest.
- The firmware must accept the wider range before any custom key works, hence
  the reflash note.
