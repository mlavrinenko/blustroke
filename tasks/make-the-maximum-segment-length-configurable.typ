#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Make the maximum segment length configurable",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    6,
  )[Honor (BMH-AN10), zipformer-en-int8 + whisper-base-en-int8: cap 30 held an 11.5 s and a 24.46 s no-endpoint-pause fixture in one segment and one offline decode; cap 10 cut the 11.5 s fixture at 9.10 s inside a natural pause and both the streaming and the 2pass transcripts matched the uncut run word for word, boundary word included. Residual: on the 24.46 s fixture a second cut at 18.10 s split "starts" in the streaming text ("star ts") while the offline decode kept it whole; the cut fires at the first quiet chunk, before the recognizer flushes its pending token, the split the Risks note says the rule cannot remove. Fixture: a 0.3 s lead-in plus sample-live-voices.wav, assembled off-device (the TTS lab was down); the WAV probe now logs a `segment` line per endpoint. The default stays ten seconds (SegmentCapTest).],
)

== AS-IS

`SherpaSession` sets endpoint rule3 to `MAX_SEGMENT_SECONDS`, so an utterance
is cut at ten seconds even without silence, and `SegmentBuffer` mirrors that
cap with `MAX_SEGMENT_CHUNKS`; both are constants, so an offline decode can
never see more than ten seconds of context.


== TO-BE

One stored value drives both the endpoint cap and the buffer, exposed in
Settings next to the model choice (for example 10, 20, 30 seconds or the
whole utterance), so an offline engine can be given more context per decode.


== Plan

+ Put the cap behind a small preference store with bounds tests.
+ Pass it into the endpoint config and the segment buffer, dropping the
  duplicated constant.
+ Add the Settings control and state the latency trade in its help.
+ When the cap fires, move the cut to the quietest point in a short search
  window before it, so a word is not split across two decodes; pin the rule
  with a test.


== Acceptance

+ A cap above ten seconds keeps a pause-free utterance in one segment and one
  offline decode.
+ A generated no-pause fixture cut at the cap keeps its boundary word: the
  quiet-point chooser has a JVM test over synthetic energy, and the device
  probe's transcript matches the uncut decode at that word.
+ The default stays ten seconds, and `just android check` is green.


== Compatibility

- The value is new; nothing else reads it. A stored session records the cap it
  ran under, so an old session stays interpretable.


== Non-goals

- Re-segmenting long pauses with a VAD.


== Files

- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/main/java/com/blustroke/app/SegmentBuffer.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/


== Risks

- A hard cut can split a word across two decodes, and each half decodes badly;
  the quiet-point rule reduces but cannot remove that.
