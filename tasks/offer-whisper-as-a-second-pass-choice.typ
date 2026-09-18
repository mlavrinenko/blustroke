#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Offer Whisper as a second-pass choice",
  priority: 4,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    18,
  )[whisper-small-multi (1.19, 1435 MB), whisper-base-multi (0.36, 806 MB) and whisper-base.en (0.27, 631 MB) pinned and measured on the Honor; language hint threaded; small's latency caveat documented],
  links: related(
    "add-a-two-pass-stt-mode.typ",
  )[extends the second-pass catalog with more models],
)

== AS-IS

- `offlineModelConfig` already knows the `whisper` family, but the catalog
  ships no Whisper entry, so the Models screen's Second pass picker offers
  only Moonshine base English (en) and SenseVoice (en+zh). A device listing
  Russian has no offline options at all: the picker filters by coverage.
- The research says Whisper is not the English accented-speech win
  (its own paper: 18.8 WER tiny vs 19.2 small accented, flat with size), but
  it is the only shipped family with broad language coverage, and the
  maintainer wants the choice.


== TO-BE

- Pinned Whisper 2-pass entries in the catalog, at least one multilingual
  (`en` and `ru` coverage) and one focused English size, downloadable like
  any other entry and selectable in the Second pass picker.
- A multilingual entry receives the active device's first language as Whisper's
  `language` hint instead of the current empty auto-detect, so a short or
  noisy segment cannot flip to the wrong language; a single-language entry
  keeps its pin.
- The entries' comments record the measured RTF/peak RSS and the caveats
  (30 s zero-pad floor, hallucination on short segments, no hotwords), and
  the measurement procedure extends `docs/android-two-pass.md`.


== Plan

+ Pick the model files from the official sherpa-onnx Whisper pages, int8
  encoder and decoder where provided; take the sha256 pins from the Hugging
  Face LFS OIDs and hash the small non-LFS files, as done for Moonshine and
  SenseVoice. Check: `ModelCatalog.parse` accepts the entries and `just
  android-model <id>` verifies every pin.
+ Thread a language hint through `OfflineSession.build` and
  `offlineModelConfig`: the service passes the active device's first
  language for a multilingual whisper entry, empty only when it names none. Check: a JVM test pins the hint for a multi-language entry and the
  pinned tag for a single-language one.
+ Fetch and push both entries, then measure with the WAV probe: English for
  the focused entry and `sample-ru.wav` for the multilingual one, using a
  Russian device. Check: RTF, peak RSS, init time and the transcript pair
  are recorded in the catalog comment.
+ Write the caveats and the new entry ids into `docs/android-two-pass.md` and
  the catalog header, and confirm the picker shows the multilingual entry
  for an `en, ru` device. Check: docs updated and a device screenshot-free
  log line shows the loaded whisper id.


== Acceptance

+ Both entries verify against their pins and can be downloaded in-app.
+ A device listing `en` and `ru` can pick the multilingual Whisper second
  pass, and a dictated Russian segment is re-recognized with the language
  hint set.
+ A single-language entry keeps its pinned language, proven by a JVM test.
+ Measured RTF, peak RSS and init time are recorded, and the hallucination
  and latency caveats are stated where the model is chosen.


== Non-goals

- Whisper as the live recognizer; it stays a second pass.
- whisper.cpp or any new native dependency; the existing sherpa build.
- A per-model tuning UI beyond the language hint.


== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/test/java/com/blustroke/app/OfflineSessionTest.kt
- docs/android-two-pass.md
- docs/android-accuracy.md


== Risks

- Whisper's 30 s zero-pad imposes a fixed ~500 ms decode floor and a large
  working set for the bigger sizes; measure before shipping `small`.
- Whisper hallucinates whole phrases on silence or very short audio; the
  0.1 s minimum segment guard helps, but the caveat must be visible, and a
  user who dislikes it can pick Moonshine instead.

