#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Negotiate a protocol version on connect",
  priority: 3,
  tags: ("proto", "firmware", "android"),
  status: done(
    2026,
    9,
    12,
  )[version characteristic + app compatibility gate; hardware read unverified],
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


== Outcome

- `Frame::Version(u8)` at opcode `0x06`; `PROTOCOL_VERSION = 1` and
  `version_bytes` are shared between firmware and both codecs. The encoded
  value is `02 00 06 01`, not the spec's `03 00 06 01`: the existing codec
  counts opcode plus payload in the length field, so a one-byte payload needs
  `02 00`. The golden corpus pins it on both sides.
- Read-only GATT characteristic `b17c9a4e-2f5d-4c8b-9a1e-6d3f0c2ab7e3` serves
  that value, unencrypted. `DongleLink` reads it once per connection and
  `LinkState.Linked.protocolVersion` carries it; the write path never checks it.
- Missing, short or undecodable maps to version 0; `ProtocolCompatibility`
  disables the Send controls and shows "Dongle firmware is older; run `just
  flash` to enable Send." while dictation keeps working.
- Commits `ef79cb4`, `cf4dd5e`, `b34f8ec`, `cc18bea`.
- Verified on hardware (2026-09-12): the app showed the warning against the
  pre-handshake image, and the warning cleared after `just flash` wrote the
  version-aware firmware. Both paths work on the real dongle.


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
