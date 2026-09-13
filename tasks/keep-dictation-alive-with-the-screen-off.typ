#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Keep dictation alive with the screen off",
  priority: 6,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    13,
  )[verified on the Honor: dictation works with the screen off, including a 10-minute soak under the battery manager],
  links: depends-on("make-pairing-reliable.typ"),
)

== AS-IS

Phase 4 measured the mic path capturing silence while the screen was locked,
but that was the probe; the foreground service that landed afterwards has
never been measured with the screen off. If Android silences the mic or kills
the process, the app can still say "Listening" while nothing reaches the
host — the worst failure mode because it is silent.


== TO-BE

With the dongle paired and Listen on, locking the screen and speaking still
types the phrase on the host, and the notification and state stay honest if
the OS silences the mic or drops the service. The behavior is measured on the
Honor, not assumed.


== Plan

+ Reproduce first: pair, press Listen, lock the screen, speak, and watch both
  the app transcript and the host.
+ Capture `adb logcat -s BlustrokeService` and look for AudioRecord errors,
  an `onDestroy`, or a dead foreground service.
+ If the mic is silenced, fix it (recording source, a partial wake lock, a
  battery-optimization exemption, or restarting the service); if the process
  is killed, restore the session when it returns.
+ Re-measure on the Honor over the same sample and record the outcome.
+ Decide from the measurement whether this is a fix or a documented limit.


== Acceptance

+ With the screen locked, a spoken phrase still reaches the host, or the task
  records a measured reason it cannot, naming the platform limit.
+ No state claims "Listening" while the mic is delivering silence.
+ A ten-minute session under the Honor's battery manager is not stopped.


== Non-goals

- Cloud STT, or any dongle-side change.


== Files

- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/Permissions.kt
- android/app/src/main/AndroidManifest.xml
- android/README.md
- ROADMAP.md


== Risks

- The failure can be OEM-specific (Honor's battery manager) and will not
  reproduce in an emulator; measure on the target.

