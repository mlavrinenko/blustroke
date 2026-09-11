#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Prove MPSL, BLE and USB HID coexist at 0x1000",
  priority: 9,
  tags: ("firmware", "hardware-gate"),
  status: done(
    2026,
    9,
    11,
  )[Gate passed on hardware: enumerates as 4c4b:4253 HID keyboard, advertises b17c9a4e-...-b7e1, typed 'hello from blustroke' over BLE; >15 min without a reset.],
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

- Yes on both halves, and no trace of #103 on this bootloader: MPSL init
  hung because every interrupt vectored through the MBR at `0x0` —
  `cortex-m-rt` does not relocate VTOR and this bootloader does not do it
  for the app. Setting `VTOR = 0x1000` and clearing PRIMASK fixed it.
- USB then needed `SoftwareVbusDetect`: MPSL owns `POWER`, so
  `HardwareVbusDetect` never reports ready, the pull-up never rises and
  the host never enumerates. Reporting detected+ready up front works.
- Evidence: `4c4b:4253 blustroke HID keyboard`, `hid-generic` input on
  `usb-0000:00:14.0-1`, service `b17c9a4e-…-b7e1` advertised, and
  `blustroke type "hello from blustroke"` typed into a host editor.
  Ran past the 10-minute mark without a reset.
- Fixes: `76c6581` (VTOR) and the follow-up VBUS commit; the stage-marker
  images `firmware/src/bin/{ble_only,led_stage}.rs` found both.

== Non-goals

- Text, the protocol, pairing, or any HID report content.


== Files

- firmware/src/main.rs
- firmware/memory.x


== Risks

- alexmoon/nrf-sdc#103 may bite; the fallback is the SoftDevice path,
  which is proven behind this bootloader.

