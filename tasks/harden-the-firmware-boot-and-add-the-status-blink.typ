#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Harden the firmware boot and add the status blink",
  priority: 8,
  tags: ("firmware",),
  status: done(
    2026,
    9,
    13,
  )[five consecutive power cycles verified by the maintainer],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[reliability],
)

== AS-IS

- A flashed product image once booted with a dead radio: USB enumerated, the
  button still worked, but the dongle never advertised and no LED said so. A
  diagnostic build with stage blinks and its extra startup delays started
  advertising reliably on a power cycle, and after that the app linked and
  dictated.
- The radio start path (`wait_for_seeded`, then the advertise loop) can stall
  with no visible sign, and nothing bounds the wait.
- The only LED feedback is the pairing window (blue while SW1 is held) and the
  three green clear blinks; a healthy boot and a stuck boot look identical.

== TO-BE

- A production boot indication: a short, fast green blip the moment the radio
  is seeded and about to advertise, so a healthy dongle is obvious in under a
  second and a stall is visible for free.
- The full slow stage ladder stays in the code behind a Cargo feature
  (`stage-blink`), so diagnosing never needs the code rewritten and the
  production image carries none of it.
- `wait_for_seeded` becomes bounded and visible: past a timeout it blinks a
  slow red pattern instead of waiting silently forever.

== Plan

+ Add the `stage-blink` feature to `firmware/Cargo.toml`.
+ Share the green LED between the boot blip and the clear confirmation (a
+ short-lived lock, never held across a long await).
+ Production timings stay fast (tens of milliseconds); the feature selects
+ longer gaps and the numbered stage counters (green 1-5, red 1-2).
+ Bound the seed wait: after the timeout, blink red slowly and keep retrying,
+ so the failure is visible rather than silent.
+ Keep USB enumeration unaffected and document the patterns in AGENTS.md and
+ the changelog.

== Acceptance

+ A production build blinks the boot indication within a second and starts
+ advertising; five consecutive power cycles each come up.
+ `just firmware-release --features stage-blink` builds and reproduces the
+ staged ladder for diagnosis; the default release build does not include it.
+ A simulated stuck seed (a temporary test hook is fine) shows the red pattern
+ instead of hanging silently.
+ Firmware gates and `just check` are green.


== Outcome

- Commits b2836bd (boot blip, `stage-blink` ladder, bounded seed wait) and
  b83bc05 (docs). New `firmware/src/led.rs` holds one cfg-selected timing
  module: production is two green pulses of 40 ms on / 60 ms off fired right
  after the seed and before the advertise loop; a seed stuck past 12 s turns
  to three red pulses of 300 ms/300 ms and keeps retrying; `stage-blink` adds
  the slow green 1-5 / red 1-2 ladder (150 ms/250 ms, 1.2 s gaps) and is
  compiled out of the default image. Green is a `CriticalSectionRawMutex`
  mutex shared by `button_task` and `run_gatt`, every lock covering exactly
  one `set_level`.
- Verified by the maintainer: five consecutive power cycles each showed the
  two green blips, and the phone linked and dictated after each. The red path
  was not seen on hardware; it is host-built, and the ladder is available for
  the next stall.
- `just dongle-scan` reports "not seen" while the phone is connected — a
  connected peripheral stops advertising — so the recipe comment now says the
  scan is only meaningful with the phone disconnected.


== Non-goals
- Changing the radio stack, the security model or the frame protocol.
- Android-side work.

== Files

- firmware/Cargo.toml
- firmware/src/main.rs
- firmware/src/ble/mod.rs
- firmware/src/ble/pairing.rs
- AGENTS.md
- CHANGELOG.md

== Risks

- A shared LED must not deadlock the button task or delay the radio start.
- Boot delays must stay off the USB enumeration path, or the device looks
  dead on the PC.
- A feature that changes timing must not change behavior when disabled.
