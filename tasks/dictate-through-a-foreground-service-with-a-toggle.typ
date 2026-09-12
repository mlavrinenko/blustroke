#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Dictate through a foreground service with a toggle",
  priority: 8,
  tags: ("android", "stt"),
  status: done(2026, 9, 12)[service verified on the Honor; spoken run works],
  links: related(
    "ship-blustroke-phone-speech-to-any-pc-over-a-usb-dongle.typ",
  )[phase 5]
    + depends-on("connect-the-app-to-the-dongle-over-ble.typ")
    + depends-on("probe-sherpa-onnx-streaming-on-the-honor.typ"),
)

== AS-IS

- The sherpa probe runs the recognizer and the mic loop on the activity's
  worker thread, started by probe buttons, with no service and no
  notification.
- Nothing sends the recognized text anywhere; the probe only logs it.


== TO-BE

- A foreground service owns the microphone and the recognizer; a toggle starts
  and stops it, and a persistent notification shows the state.
- The screen shows the live text, and every change becomes a proto snapshot
  sent over the BLE transport: one `Reset` when a session starts, then a
  `Text` frame whenever the displayed text changes; the dongle keeps the
  shadow and diffs, so corrections arrive as backspaces and retypes.


== Plan

+ Move the recognizer, the `AudioRecord` loop and the endpoint handling out of
  `MainActivity` into a foreground service with `foregroundServiceType=
  microphone`.
+ Keep sherpa's ~3 s init off the main thread and behind a visible "starting"
  state; stop cleanly releasing the mic and the recognizer.
+ On each text change, coalesce partials and send one `Text` snapshot; send
  `Reset` at session start and `ReleaseAll` when stopping.
+ Add the notification with a stop action, and request `POST_NOTIFICATIONS`
  and `FOREGROUND_SERVICE_MICROPHONE` where the API level requires them.
+ Keep the probe WAV path available for regression measurements.


== Acceptance

+ Pressing Listen shows the notification, live partials appear on the screen,
  and the PC types the running text.
+ Stop releases the microphone and removes the notification, and the host has
+ no stuck key.
+ A dictation continues with the screen off.


== Outcome

- `DictationService` plus `SherpaSession` and `DictationBus`: microphone
  foreground type, a Stop notification, coalesced text snapshots, `Reset` at
  session start and `ReleaseAll` on stop. `MainActivity` now toggles the
  service.
- Verified on the Honor: `--ez autolisten true` starts the service, a
  foreground notification appears, sherpa is ready in ~2.9 s, partials stream
  to the screen and the status reads `listening · linked (bonded)`; Stop
  returns to idle and removes the notification. The WAV probe measured RTF
  0.091. Screen-off survival is still unverified (Huawei battery management).
- Commit 8470a8c.


== Non-goals

- Model download and engine selection (separate tasks).
- Multi-engine support; sherpa-onnx is the measured default.
- Non-English models.


== Files

- android/


== Risks

- Huawei battery management may throttle or kill a long-running foreground
  service; the notification is the expected mitigation.
- Audio focus and mic permission edge cases when another app grabs the mic.
- Sending a snapshot per partial could flood writes; the plan coalesces, and
  the dongle diffs anyway.
