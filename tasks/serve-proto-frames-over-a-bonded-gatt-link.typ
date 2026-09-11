#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Serve proto frames over a bonded GATT link",
  priority: 8,
  tags: ("firmware", "ble", "security"),
  status: wip(2026, 9, 11)[pairing button is SW1 on P1.06; reset stays for DFU],
  links: depends-on(
    "prove-mpsl-ble-and-usb-hid-coexist-at-0x1000.typ",
    "define-the-proto-frame-codec-and-golden-vectors.typ",
  )
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 3],
)

== AS-IS

The phase 1 spike only advertises and enumerates; there is no GATT service,
no frame reception and no pairing gate. Nothing carries the proto codec into
the dongle yet.


== TO-BE

The dongle advertises `SERVICE_UUID` with a writable RX characteristic and
accepts frames only from a bonded, encrypted peer. Writes accumulate into a
bounded buffer and decode through `proto`; a malformed or oversized frame is
rejected without a panic. Bonding is possible only while the button is held
(LED on), and the control runner has run before advertising starts.


== Plan

+ Add the pinned embassy/trouble/nrf-sdc dependencies to `firmware/`.
+ Build the GATT server with a bounded accumulator and the `proto` decoder.
+ Gate writes on `is_bonded_peer() && security_level()?.encrypted()`; an
  unauthorized write disconnects the peer.
+ Open the pairing window from the button: `set_bondable(true)` in the
  Connected event, closed again when the window ends; long-press clears.
+ Encode and return nothing yet (the typer task owns output); log frames.
+ Desk test: `blustroke type "hi"` connects and the firmware logs the text.


== Acceptance

+ The dongle advertises and `blustroke type "hi"` reaches the write handler.
+ A write from a non-bonded peer is refused and the link drops.
+ No advertising happens before the control runner has seeded the RNG.
+ `just check` is green, firmware arms included.


== Non-goals

- Typing strokes; that is the next task.
- Multi-bond; one phone only.


== Files

- firmware/Cargo.toml
- firmware/src/main.rs
- firmware/src/ble.rs
- firmware/memory.x


== Risks

- Issue alexmoon/nrf-sdc#103 may still bite at 0x1000; the S140 fallback from
  var/research/3.md is the documented escape hatch.
- trouble-host 0.8 is young; the write-permission checks are ours, not the
  library's, so they get tests as far as host-side units allow.

