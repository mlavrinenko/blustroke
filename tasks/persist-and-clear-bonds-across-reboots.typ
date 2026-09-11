#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Persist and clear bonds across reboots",
  priority: 7,
  tags: ("firmware", "storage", "security"),
  status: wip(
    2026,
    9,
    12,
  )[store in the top app pages; sequential-storage over nrf\_mpsl::Flash],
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

