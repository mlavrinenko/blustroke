#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Build the offline decode queue",
  priority: 6,
  tags: ("android", "stt"),
  status: done(
    2026,
    10,
    7,
  )[SpeechSegmenter.kt: a SpeechDetector seam over sherpa's Vad and a SherpaSpeechDetector.build that sets silero maxSpeechDuration from SegmentCap (UNTIL\_PAUSE -> SherpaSession.NO\_SEGMENT\_CAP\_SECONDS); SpeechSegmenter consumes 100 ms chunks on an absolute sample cursor, emits closed AudioSpans from the detector's own segments, force-closes at the cap's quiet point through QuietCut, hard-cuts at the cap, flushes the tail on stop and releases the detector. OfflineQueue.kt: AudioSpan/SpanAudio/OfflineSegment plus a one-worker queue that decodes serially through OfflineDecoder, taking passed audio or a SpanAudio slice, warning and skipping a null slice, reporting (seconds, elapsedMs) and the RTF log, delivering in submission order, dropping queued and in-flight work on invalidate, and queueing the decoder release behind an in-flight decode on close. 13 hermetic JVM tests (6 segmenter: several windows, quiet cut, hard cap, UNTIL\_PAUSE, exact adjacent concatenation, stop flush/release; 7 queue: order and payload, slicing, null-slice skip, invalidate mid-decode, pending to zero, close-behind-decode, RTF report) all pass; just android test green (2m16s); just check green with every gate rule fresh; outdatty.lock re-confirmed android-build.],
  links: parent("drop-the-second-pass-and-let-any-model-dictate.typ"),
)

== AS-IS

`SecondPass` (`SecondPass.kt`) holds one segment's audio in memory and decodes
it only when the streaming recognizer ends an utterance. Nothing turns a
continuous mic stream into windows for an offline engine, nothing hands a
worker audio that is no longer in memory, and no ordered queue exposes a
backlog a UI could show. `SessionWriter.flush()` already lets a reader see
the audio written so far, but no helper reads an arbitrary sample range back.


== TO-BE

`SpeechSegmenter` closes 100 ms mic chunks into `AudioSpan`s: silero VAD
speech segments, force-closed at a quiet point once the configured
`SegmentCap` is near, tail flushed on stop. `OfflineQueue` holds only spans
and decodes them serially off the audio thread through an `OfflineDecoder`,
reporting each `OfflineSegment` (text, segment-relative words, absolute
span, index) in submission order. A span's audio comes from an injected
`SpanAudio` that slices the live session recording; a caller that already
holds the samples passes them beside the span instead. `invalidate()` drops
queued and in-flight work, `pending` counts the backlog, and `close()`
releases the decoder behind any in-flight decode. The queue uses the
existing `OfflineDecoder`/`OfflineResult`; the retire task moves them out of
`SecondPass.kt`, same package, so nothing here changes with that move.


== Plan

+ Add `SpeechSegmenter` over a `SpeechDetector` seam (sherpa's `Vad`:
  `acceptWaveform`, `isSpeechDetected`, `empty`/`front`/`pop`, `flush`,
  `reset`); it tracks the absolute sample cursor, returns closed spans, and
  force-closes at the cap's quiet point through the existing `QuietCut`.
+ Add `AudioSpan`, `SpanAudio`, `OfflineSegment`, `OfflineQueue`; move
  `OfflineDecoder` and `OfflineResult` out of `SecondPass.kt`.
+ JVM tests with a fake detector and an in-memory slicer: several windows,
  the cap's quiet cut, ordered results, `invalidate` during a decode,
  `pending` draining to zero, and adjacent spans concatenating to the exact
  fed audio.
+ Run `just android test` and `just android check`.


== Acceptance

+ Adjacent spans' samples concatenate to the exact fed audio, and the joined
  window texts carry no word lost or duplicated at a boundary.
+ Results arrive in submission order; after `invalidate()` no result from the
  dropped work is delivered.
+ `pending` falls to zero as the queue drains, and `close()` never releases
  the decoder under an in-flight decode.
+ `just android test` and `just android check` are green.


== Non-goals

- Wiring into `DictationService`, the bus or any screen.
- Removing `SecondPass`; its tests stay green until the retire task.


== Files

- android/app/src/main/java/com/blustroke/app/OfflineQueue.kt (new)
- android/app/src/main/java/com/blustroke/app/SpeechSegmenter.kt (new)
- android/app/src/main/java/com/blustroke/app/SecondPass.kt
- android/app/src/test/java/com/blustroke/app/OfflineQueueTest.kt (new)
- android/app/src/test/java/com/blustroke/app/SpeechSegmenterTest.kt (new)


== Risks

- The native VAD's pop timing differs from the fake's; the service must flush
  on stop, or a session's last words are never decoded.
- A real VAD segment carries no quiet point at the cap; the hard cap stays
  the fallback, exactly as on the streaming path.

