#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Make the engine a model choice",
  priority: 5,
  tags: ("android", "stt"),
  status: proposed(2026, 9, 30),
  links: related("record-measured-rtf-per-model-on-this-phone.typ")[phase]
    + related(
      "add-the-qwen3-asr-offline-family-and-its-tokenizer-directory.typ",
    )[phase]
    + related("make-the-maximum-segment-length-configurable.typ")[phase]
    + related("drop-the-second-pass-and-let-any-model-dictate.typ")[phase]
    + related("transcribe-a-stored-session-in-one-batch.typ")[phase]
    + related("add-qwen3-asr-1-7b-as-an-offline-catalog-entry.typ")[phase],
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

+ Record measured latency per model on this phone and show it in the picker.
+ Add the Qwen3-ASR offline family and its tokenizer directory.
+ Make the maximum segment length configurable.
+ Drop the second pass and let any model dictate.
+ Batch-transcribe a stored session with an offline model.
+ Add Qwen3-ASR-1.7B as an offline catalog entry.


== Acceptance

+ Every phase is done and no task, doc or preference mentions a second pass.
+ A streaming engine dictates live exactly as today; an offline engine types
  each segment when its decode returns.
+ The models screen shows a measured latency once the model has run once.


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

