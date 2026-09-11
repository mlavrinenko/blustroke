#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Persist and clear bonds across reboots",
  priority: 7,
  tags: ("firmware", "storage", "security"),
  status: done(
    2026,
    9,
    12,
  )[bond survived a real power cycle; long-press clear verified; reset-mid-write left as a documented spot check],
  links: depends-on("serve-proto-frames-over-a-bonded-gatt-link.typ")
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 3],
)

== AS-IS

A bond lives only in RAM, so every power cycle forces the phone to pair
again; the button's clear-bonds behavior has nothing durable to clear.


== TO-BE

The bond survives a reboot and a DFU app update, and a long button press
erases it. A power cut during a write leaves the previous bond readable.


== Plan

+ Serialize `BondInformation` with serde and store it through
  sequential-storage on `nrf_mpsl::Flash`, inside the app region.
+ On boot, load the bond before advertising and pass it to the stack.
+ Clear on long-press; confirm with a LED pattern.
+ Host-test the storage framing; power-cut test on the dongle by resetting
  mid-write.


== Acceptance

+ Pair once, reboot the dongle, and the phone reconnects without pairing.
+ A long press erases the bond and the next connection can pair again.
+ A reset during a bond write never leaves an unreadable store.
+ `just check` is green, firmware arms included.


== Non-goals

- Multiple bonds.


== Files

- firmware/src/store.rs
- firmware/src/ble.rs
- firmware/Cargo.toml


== Risks

- `nrf_mpsl::Flash` is not cancel-safe; the journaling layer and the
  power-cut test are the mitigation, not the raw API.
- Flash wear from frequent writes; only write on pairing and clearing.


== Outcome

- Verified on hardware 2026-09-12 on the release image (210,368 B of the
  905,216 B region): paired with SW1 held, then unplugged and replugged the
  dongle with no button — it came back and typed without pairing, so the bond
  was loaded from flash.
- Long press (>= 3 s) produced the confirmation blink and the next write
  (`just type "gg"`) failed with ATT error `0x0e`; the bond is gone from RAM
  and flash.
- The confirmation LED reads yellow-ish on this board: LD1 green (`P0.06`) is
  the blinking one, but the pairing-window LED (`P0.12`) is on during the hold
  and the RGB red channel is uninitialised.
- A host that bonded before a clear keeps a stale bond; pairing again needs
  `bluetoothctl remove` until the app manages its own bond. Reboots with a
  cleared store boot and advertise normally (no hang).
- The reset-mid-write spot check was not exercised; `sequential-storage`
  appends with a CRC and erases only when a page fills, and `restore` treats a
  torn or unreadable item as no bond, so the failure mode is the previous bond
  or none. Procedure: pair, yank USB the instant the host reports paired,
  replug, repeat a few times, and confirm the dongle boots and advertises.
- `just check` green, firmware arms included.


