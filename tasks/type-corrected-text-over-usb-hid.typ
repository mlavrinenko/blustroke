#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Type corrected text over USB HID",
  priority: 8,
  tags: ("firmware", "hid"),
  status: proposed(2026, 9, 11),
  links: depends-on(
    "serve-proto-frames-over-a-bonded-gatt-link.typ",
    "derive-minimal-corrections-from-text-snapshots.typ",
  )
    + related(
      "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
    )[phase 3],
)

== AS-IS

The dongle can receive frames but has no shadow text, no diff application and
no USB HID output; the phase 1 typist, if any, is throwaway.


== TO-BE

The firmware keeps a bounded shadow copy of the last snapshot, applies
`proto::plan` to each Text frame, and types the strokes as 8-byte boot
keyboard reports through embassy-usb. ReleaseAll clears held keys, and a
disconnect or re-enumeration releases everything before accepting new input.


== Plan

+ Add the HID writer with an 8-byte report and one press/release per stroke.
+ Hold the shadow text in the frame accumulator's bounded buffer and call
  `proto::plan` on every Text frame.
+ Implement `set_protocol` to accept Boot; reset local HID state when the
  host re-enumerates.
+ Map ReleaseAll and a disconnect to a release-all report.
+ Desk test: type `hello`, then `hello world`, then `hel`, and read the host
  text; unplug and replug to confirm no stuck key.


== Acceptance

+ The corrected text on the host matches the last snapshot for append,
  replace and delete sequences.
+ ReleaseAll and a disconnect leave no key held.
+ `just check` is green, firmware arms included.


== Non-goals

- Non-US layouts; the layout trait exists for them.
- Flow control back to the phone.


== Files

- firmware/src/hid.rs
- firmware/src/main.rs
- firmware/src/ble.rs


== Risks

- HID timing: too fast a press/release pair drops characters on some hosts;
  tune the inter-stroke delay from the desk test.
- The host's active layout decides the characters; a non-US host mistypes
  even correct scancodes.

