#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Diarize transcripts from any engine",
  priority: 5,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    10,
    7,
  )[The diarizer's runs are the attribution authority: a word takes the run its token times overlap (with a 0.25 s edge tolerance for the segmentation's quantisation), the span-dominant fallback is gone, and a region where two runs concur is labelled overlap/uncertain in the transcript (underlined) and the export (`[overlap]` lines, JSON version 2 with an `overlap` flag). An engine without token times (the pinned Whisper and Moonshine exports) decodes each diarizer run as its own unit: `DiarizationPass.split` runs the pass's engine on its worker, and `OfflineQueue` cuts the span at those runs, decodes each and labels the words by construction. `min_duration_on` defaults to 0.2 s and `min_duration_off` to 0.4 s, so a 0.3 s interjection is its own turn, pinned by JVM tests; the Honor re-ran the four-voice fixture at 47/47 words (cap 8, CAM++). The interruption fixture recipe is in scripts/say.sh; the TTS lab was unreachable, so it was not generated or probed.],
  links: depends-on("drop-the-second-pass-and-let-any-model-dictate.typ")
    + depends-on("spike-target-speaker-asr-for-overlapped-speech.typ"),
)

== AS-IS

Diarization rides the streaming session: the live layer labels the streaming
words as they arrive, and the final pass colors segments from the session
audio. In sherpa-onnx v1.13.8, SenseVoice and the offline CTC/transducer
families always report token times; Moonshine and Qwen3-ASR report none; and
Whisper reports them only from models exported with attention, which the
pinned `csukuangfj/sherpa-onnx-whisper-*` files are not. The diarizer itself
runs on the audio, independent of the recognizer, and its powerset
segmentation can mark overlap, but nothing attaches its runs to an offline
engine's words.


== TO-BE

The diarizer's speaker runs are the attribution authority, for any engine.
Alternating interruptions need no token times: each run's audio is decoded as
its own unit, or a window's words are attributed by their token times where
the engine reports them, so every word carries the speaker of the run it came
from. True simultaneous overlap is never guessed: a region where runs concur
is labelled overlap/uncertain in the session UI and the export.


== Plan

+ Feed the diarizer from the engine-independent audio path and consume its
  runs, overlap included.
+ Attribute by token times when the engine reports them (SenseVoice and the
  offline CTC/transducers always; Whisper once its catalog files are
  re-exported with attention), and otherwise decode each run's audio as its
  own unit.
+ Tune `minDurationOn` to about 0.2 s and `minDurationOff` to 0.3-0.5 s, so a
  short interjection is a turn rather than a bridged pause; pin the rules with
  JVM tests.
+ Label concurrent runs overlap/uncertain in the session UI and the export.
+ Probe the four-voice fixture and a new interruption fixture on the Honor.


== Acceptance

+ With an offline engine and alternating speakers, each word carries its own
+ speaker; no word is attributed by a span heuristic.
+ A 0.3 s interjection survives as its own turn.
+ A region where two runs overlap is labelled overlap/uncertain, never one
+ speaker.
+ `just android check` and `just fix-check` are green.


== Non-goals

- Target-speaker ASR or source separation; the pinned stack cannot separate
  simultaneous voices, only label them uncertain.
- Word times from Qwen3-ASR itself; sherpa's forced-aligner support is an
  open PR (k2-fsa/sherpa-onnx#3984) and lands no earlier than the family.


== Files

- android/app/src/main/java/com/blustroke/app/Diarization.kt
- android/app/src/main/java/com/blustroke/app/WordTimeline.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/ui/sessions/
- docs/android-diarization.md


== Risks

- Turn-scoped decodes are short, and very short audio degrades ASR; prefer
  the engine's own token times whenever it has them.
- The pinned Whisper ONNX files carry no attention output, so its timestamps
  need re-exported models (the script from PR #2945) before the flag matters.
- Diarizer boundary errors leak into attribution; the interruption fixture is
  how we see them.
