#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Make the engine a model choice",
  priority: 5,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    7,
  )[All eight phases landed and the audit is clean: no code, doc or preference names a second pass outside the retired sidecar key, the models screen shows the phone's measured latency, and the selected family decides whether dictation streams or decodes offline.],
  links: related("record-measured-rtf-per-model-on-this-phone.typ")[phase]
    + related(
      "add-the-qwen3-asr-offline-family-and-its-tokenizer-directory.typ",
    )[phase]
    + related("make-the-maximum-segment-length-configurable.typ")[phase]
    + related("drop-the-second-pass-and-let-any-model-dictate.typ")[phase]
    + related("transcribe-a-stored-session-in-one-batch.typ")[phase]
    + related("add-qwen3-asr-1-7b-as-an-offline-catalog-entry.typ")[phase]
    + related("diarize-transcripts-from-any-engine.typ")[phase]
    + related("spike-target-speaker-asr-for-overlapped-speech.typ")[phase 0],
)

== AS-IS

The live engine is always a streaming family. `ModelPrefs` stores an
`activeId` (streaming only) and a separate `secondPassId`; `OfflineSession`
builds offline recognizers only for the second pass; the models screen hides
the second pass behind a separate radio (`ui/models/ModelRow.kt`); the brand
bar carries an `x2` badge. Only a streaming model produces the text a user
sees while speaking.


== TO-BE

One engine selection: any installed catalog entry may be the engine, and its
family decides the mode. A streaming family keeps today's live dictation. An
offline family (Whisper, Moonshine, SenseVoice, Qwen3-ASR) types each
segment's text as soon as its decode returns, in order. The second-pass
setting, its dual-model warm set, its revision race and its stored session
field are gone. The picker shows what the choice costs: the phone's measured
latency once the model has run, the catalog reference before that.


== Plan

+ Spike target-speaker ASR for overlapped speech — first, because its outcome
  decides whether a separation front-end sits between capture and ASR
  (`tasks/spike-target-speaker-asr-for-overlapped-speech.typ`).
+ Make the maximum segment length configurable — the decode delay
  (`tasks/make-the-maximum-segment-length-configurable.typ`).
+ Record measured latency per model on this phone and show it in the picker
  (`tasks/record-measured-rtf-per-model-on-this-phone.typ`).
+ Drop the second pass and let any model dictate
  (`tasks/drop-the-second-pass-and-let-any-model-dictate.typ`).
+ Diarize transcripts from any engine
  (`tasks/diarize-transcripts-from-any-engine.typ`).
+ Batch-transcribe a stored session with an offline model
  (`tasks/transcribe-a-stored-session-in-one-batch.typ`).
+ Add the Qwen3-ASR offline family and its tokenizer directory
  (`tasks/add-the-qwen3-asr-offline-family-and-its-tokenizer-directory.typ`).
+ Add Qwen3-ASR-1.7B as an offline catalog entry
  (`tasks/add-qwen3-asr-1-7b-as-an-offline-catalog-entry.typ`).


== Acceptance

+ Every phase is done and no task, doc or preference mentions a second pass.
+ A streaming engine dictates live exactly as today; an offline engine types
  each segment when its decode returns.
+ The models screen shows a measured latency once the model has run once.


== Decisions

- One engine: the selected catalog entry. Its family decides the mode; there is
  no second model.
- An offline engine types each window's text the moment its decode returns, in
  order. The queue is never dropped; when the model is slower than real time
  the text trails the speech, the pending audio is the session's own recording
  rather than unbounded memory, and the backlog is visible.
- Commands are recognized in the text of any engine, cut from the transcript
  and executed; they are not streaming-only.
- No special handling for a moved host caret: the dongle already owns the text
  region and the snapshot diff heals it, in both modes.
- Boundaries come from the pinned silero VAD (the diarizer already runs it) or
  the configured cap; a cap cut prefers the quietest point over a mid-word cut.
- Diarization works with any engine: labels come from the diarizer's audio runs
  and attach to the decoded text. A turn is decoded on its own (or attributed
  by token times when the engine reports them); a region where two runs overlap
  is labelled overlap/uncertain, never guessed.
- Latency is the phone's own, measured on the model's first run and shown from
  then on; the catalog `rtf` is a labelled reference until then, with no
  calibration clip.
- The overlapped-speech spike runs first, because it is foundational: whether
  a separation front-end sits between capture and ASR changes the engine and
  diarization phases. Qwen3-ASR lands after the foundation, 0.6B first and
  1.7B waiting on k2-fsa/sherpa-onnx#3535 with a re-check date.
- Out of scope: streaming partials from offline models, cloud recognition, and
  hotwords for offline models.


== Non-goals

- Streaming partials from an offline model.
- Cloud recognition.


== Files

- android/app/src/main/java/com/blustroke/app/
- android/app/src/main/assets/model-catalog.txt
- docs/
- ROADMAP.md


== Risks

- An offline engine slower than real time builds a backlog; the queue policy
  decides whether text trails the speech or is dropped.
- Endpointing today comes from the streaming recognizer; an offline engine
  needs VAD-based boundaries.

