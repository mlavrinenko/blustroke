#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Transcribe a stored session in one batch",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    7,
  )[A row's Transcribe… action decodes the stored audio with any installed offline model on the service's own worker: the same silero segmenter and chunk size as a live offline dictation, progress on the bus, cancel at the next window, Copy/Send when done. Device check over the four-voice fixture: byte-identical to the per-segment run, decode RTF 0.28-0.35, peak RSS 576 MB, 402 characters.],
  links: depends-on("drop-the-second-pass-and-let-any-model-dictate.typ"),
)

== AS-IS

`SessionStore` writes every session's 16 kHz `audio.pcm` and `meta.json`, the
Sessions screen lists and reopens them, and a diarization probe re-runs the
diarizer over one. There is no way to run an offline model over the stored
audio, so a model too slow for per-segment dictation has no use at all.


== TO-BE

The Sessions screen transcribes a stored session with any installed offline
model, whole file on one worker, showing progress and the result, which can
be sent to the host or copied. This is where a 1.7B-class model belongs.


== Plan

+ Add the action and a model picker to the session UI, gated on the model's
  files being installed.
+ Decode the stored PCM in bounded windows (the configured segment cap) and
  join the text, logging RTF as it goes.
+ Send the result through the existing session and link path, and keep the
  live engine untouched.


== Acceptance

+ A stored session transcribes with an offline model, and the text matches a
  per-segment run over the same audio.
+ The pass is cancellable and never blocks dictation.
+ `just android check` and `just fix-check` are green.


== Non-goals

- Editing the stored transcript in place.


== Files

- android/app/src/main/java/com/blustroke/app/ui/sessions/
- android/app/src/main/java/com/blustroke/app/SessionStore.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt


== Risks

- none
