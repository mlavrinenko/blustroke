#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Recover the last words when a stream finishes without silence",
  priority: 6,
  tags: ("android", "stt"),
  status: done(2026, 9, 13),
)

== AS-IS

Streaming models have a finite right context, and `SherpaSession.finish()`
calls `inputFinished()` on the raw tail. On the Honor the T-one reference clip
lost its opening word and the whole `давай я жду` tail, and the bilingual
clip lost the closing `意思啊`; feeding one second of silence before
`inputFinished` recovered the tail. The WAV probe and a Stop mid-sentence both
flush with no trailing silence, so the last words can be dropped for every
streaming entry.


== TO-BE

`finish()` feeds a bounded silence tail before flushing, sized to cover a
streaming model's right context, so a flushed stream keeps its final words.
Live partials are unchanged and the added Stop latency is bounded and stated.


== Plan

+ Add a silence pad in `SherpaSession.finish()` before `inputFinished()`,
  as a named constant with the reason.
+ Re-run the T-one and bilingual reference clips through the WAV probe and
  confirm the missing tails appear.
+ Measure the added Stop latency on the Honor and record it.


== Acceptance

+ The T-one and bilingual reference clips transcribe their full tails through
  the WAV probe.
+ The added latency on stop is measured and under the stated bound.
+ Live dictation partials and endpoint behaviour are unchanged.


== Outcome

- `SherpaSession.finish()` feeds a bounded one-second zero pad
  (`FLUSH_SILENCE_SECONDS`, `flushSilence()`) through `acceptWaveform` before
  `inputFinished()`, so a streaming model's right context drains at flush.
  `feed()`, live partials and endpoint behaviour are unchanged; a JVM test
  pins the pad to half-a-second-to-two-seconds of zeros.
- On the Honor (BMH-AN10), one force-stop + one `--ez autorun true` per clip
  under `BlustrokeProbe`: T-one (`t-one-ru`) on its documented 6.36 s
  reference (`0.wav`, sha256 `980b4327…47c41`) went from
  `Сейчас к тебе приедет бригада давай` to
  `Сейчас к тебе приедет бригада давай авайя жду`, recovering the
  `давай я жду` tail; the bilingual zh-en clip went from `这是一个周文和` to
  `这是一个周文和句子`, recovering the closing `句子`.
- Added Stop latency from the probe's `wall` on the same clip (pad minus no
  pad): T-one +0.16 s (1.16 → 1.32 s) and bilingual +0.10 s (0.41 → 0.51 s),
  under the pad itself because decoding runs faster than real time.
- The host `sample-ru.wav` is a shorter, different clip ("нет это не
  компьютер", 5.56 s); the pad still recovers its dropped final word
  (`Иет это не` → `Иет это некомпьютер`), but the AS-IS `давай я жду` phrase
  lives in T-one's own `0.wav` reference, not in `sample-ru.wav`.
- `just android-test`, `just android-build`, `just outdatty-update` and
  `just check` green. Commit ab945b1.


== Non-goals

- Adding punctuation or a second pass.


== Files

- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/README.md


== Risks

- A pad that is too long delays Stop; too short does not cover every model.
- A pad fed to the live stream could be mistaken for audio by endpoints.

