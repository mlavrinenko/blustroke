#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Prove MPSL, BLE and USB HID coexist at 0x1000",
  priority: 9,
  tags: ("firmware", "hardware-gate"),
  status: proposed(2026, 9, 11),
  links: depends-on(
    "stand-up-the-firmware-workspace-for-thumbv7em-none-eabi.typ",
    "build-nrfdfu-from-source-and-add-a-just-flash-recipe.typ",
  )
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 0 gate],
)

== AS-IS

It is unverified whether `nrf-mpsl` init survives the Nordic MBR
forwarder with the app at `FLASH 0x1000`; upstream issue #103 is open for
exactly that layout, on older versions.


== TO-BE

A measured decision: firmware that initializes MPSL, advertises as a BLE
peripheral and enumerates as a USB HID keyboard at `0x1000`, or a
recorded reason it cannot and the S140 fallback from `var/research/3.md`.


== Time-box

(turns: 1)

== Plan

+ Write the minimal embassy app: MPSL init, one advertising set, a USB
  HID keyboard interface.
+ Flash via `just flash`; watch `journalctl -k` and `lsusb` for the HID
  interface, and `bluetoothctl` for the advertisement.
+ Add a fail-safe-to-DFU path (panic/reset writes the bootloader magic) so
  a crash does not need a physical reset.
+ Leave it running and re-check after 10 minutes.


== Acceptance

+ `lsusb`/`journalctl -k` show a HID keyboard from the dongle.
+ `bluetoothctl scan` shows the advertised name.
+ No crash or USB re-enumeration over a 10 minute run.


== Outcome

- TODO: the decision, with the measurement behind it

== Non-goals

- Text, the protocol, pairing, or any HID report content.


== Files

- firmware/src/main.rs
- firmware/memory.x


== Risks

- alexmoon/nrf-sdc#103 may bite; the fallback is the SoftDevice path,
  which is proven behind this bootloader.

