#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Stream the session audio to app storage",
  priority: 7,
  tags: ("android", "sessions"),
  status: done(
    2026,
    9,
    21,
  )[Recorded 31.8 s of the en/ru fixture on the Honor: 508800 samples / 1017600 bytes, real audio (RMS 353, near-silent tail after playback); switch off wrote no directory and logged 'recording is off'. Live memory now holds only the 20 s window; SessionAudio stays for that window. Added just android record-session/sessions because a fixed sleep played the fixture before the phone finished loading models.],
  links: related(
    "record-and-reopen-dictation-sessions.typ",
  )[child of the session storage umbrella],
)

== AS-IS

A session's audio lives only in RAM: `SecondPass` keeps the last 12 s of
each segment for the offline pass, and `SessionAudio(600f)` in
`DictationService.kt` keeps up to ten minutes when diarization is on. Stop
drops both, so nothing survives the process and a long session cannot be
re-diarized in full.


== TO-BE

Every Listen session writes its captured 16 kHz mono 16-bit PCM to an
app-private file as it arrives, so live memory stays bounded (only the 20 s
rolling window remains) and the whole session is available afterwards. A
`SessionStore` creates, appends to, lists and deletes sessions; a Settings
switch turns recording off.


== Plan

+ Add `SessionStore` over `filesDir/sessions/<id>/` with `audio.pcm` and a
  `meta.json`, JVM-tested over a temp directory.
+ Open a session when listening starts, append each captured chunk through
  a buffered writer, close it on Stop; drop `SessionAudio` and its
  ten-minute constant.
+ Add the `keep_recordings` switch (default on) in a Settings -> Sessions
  section, with strings in en, ru and zh.
+ Test the store round-trip and that the switch off writes nothing.
+ Add `just android record-session` (waits for the service's `mic capture
  started` line before playing, so a slow model load never clips the start)
  and `just android sessions`; the service logs `session: recorded Ns` on
  close so the recipe can wait for it.


== Acceptance

+ A 30 s session leaves a readable PCM file whose samples match the
  captured audio, plus a meta entry.
+ With the switch off no file is written and the list does not grow.
+ The live path holds no whole-session buffer.


== Non-goals

- Reading a session back into the app (the next child).


== Files

- android/app/src/main/java/com/blustroke/app/SessionStore.kt (new)
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/SessionPrefs.kt (new)
- android/app/src/main/java/com/blustroke/app/ui/settings/SessionsSection.kt (new)
- android/app/src/main/java/com/blustroke/app/ui/settings/SettingsNav.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/SettingsScreen.kt
- android/app/src/test/java/com/blustroke/app/SessionStoreTest.kt (new)
- android/app/src/test/java/com/blustroke/app/ui/settings/SettingsNavTest.kt
- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- scripts/android-record-session.sh (new)
- scripts/android-sessions.sh (new)
- .just/android.just
- android/README.md


== Risks

- Flash wear and battery from continuous writes; buffer in blocks and flush
  on Stop.
- Free space: stop recording with a log when the store cannot write.

