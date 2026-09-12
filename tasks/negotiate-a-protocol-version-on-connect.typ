#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Negotiate a protocol version on connect",
  priority: 3,
  tags: ("proto", "firmware", "android"),
  status: proposed(2026, 9, 12),
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 6]
    + depends-on("send-key-chords-from-the-app.typ"),
)

== AS-IS

- The protocol has no version or capability exchange. The `0x05` key chord is
  a new opcode, and the firmware drops an unknown opcode without a reply, so a
  stale dongle silently ignores a Send and the user sees nothing instead of an
  error.


== TO-BE

- On connect, or in answer to `Ping`, the dongle reports a protocol version and
  the capabilities it supports. The app disables or warns about a feature the
  firmware cannot serve, and names the fix rather than failing silently.


== Plan

+ Extend the `0x03 Ping` exchange, or add a `0x06 Version` reply, carrying a
  small version number and optionally an opcode bitmap.
+ Have the dongle answer it in the GATT path, before any other frame is served.
+ On link, the app compares the reported version with the one it needs and
  surfaces a plain message ("dongle firmware is older; run just flash").
+ Pin the exchange in the shared golden vectors and the Kotlin mirror.


== Acceptance

+ A dongle with old firmware produces a visible, actionable message in the app
  instead of a silent no-op.
+ A matching dongle negotiates silently and every feature works.
+ The exchange is covered by the golden vectors on both sides.


== Non-goals

- Remote firmware updates over BLE; flashing stays USB DFU.
- Backward compatibility with a firmware that predates the negotiation.


== Files

- proto/
- firmware/src/
- android/
- ROADMAP.md


== Risks

- Version drift only matters while an old image is still installed; keep the
  handshake cheap and do not gate the hot path on it.
- A capability bitmap invites feature negotiation complexity; a single version
  number may be enough.
