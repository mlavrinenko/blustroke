#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add Parakeet TDT 0.6B v3",
  priority: 4,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF and RSS still pending],
  links: depends-on("add-gigaam-v4-as-an-offline-transducer.typ")[the family arm]
    + depends-on("bump-sherpa-onnx-to-2-0-3.typ")[the TDT beam fix]
    + related("honor-the-beam-choice-on-an-offline-nemo-transducer.typ")[the beam comparison],
)

== AS-IS

The `nemo-transducer` arm lands with GigaAM, so a NeMo transducer package is
selectable. Parakeet TDT 0.6B v3 (NVIDIA, CC-BY-4.0) is the accuracy flagship:
25 European languages, FLEURS en 4.85, de 5.04, fr 5.15, es 3.45, ru 5.51, and
640 MB of files. The language registry lists only en, ru and zh, so an entry
naming de, fr or es fails `ModelCatalog.load`. On v1.13.8 a NeMo TDT under
`modified_beam_search` drops speech; the fix is in v2.0.2, so the bump is a
hard prerequisite for beam. This entry ships greedy either way: the offline
path does not read the beam choice yet, so the comparison is its own task.

== TO-BE

`parakeet-tdt-0-6b-v3` is a catalog entry covering the five layouts, measured
on the Honor, and the registry names German, French and Spanish so the picker
and Settings can label them.

== Plan

+ Add `de`, `fr` and `es` to `languages.txt` with their display names. It is a
  data change: `ModelCatalog.load` fails on a tag the registry does not list.
  The dongle already carries those three layouts, so the Devices screen stops
  showing the raw tags at the same time.
+ Add the catalog entry: `name Parakeet TDT 0.6B v3 int8`, `encoder.int8.onnx`,
  `decoder.int8.onnx`, `joiner.int8.onnx`, `tokens.txt` and the shared
  `silero_vad.onnx`, from
  `huggingface.co/csukuangfj/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8`;
  `mode offline`, `family nemo-transducer`, `languages en ru de fr es`, `size 640`.
+ Pin each file's sha256 from the repo's LFS oid, or write `unpinned` for a
  first `just android model` run and record the hash it prints.
+ Add the JVM test: the catalog parses the entry with all five tags.
+ Fetch and install: `just android model parakeet-tdt-0-6b-v3`, `just android
  install`, `just android push-models`.
+ Measure with the WAV probe: activate the entry in the picker, then
  `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample-de.wav`
  for each of `sample.wav`, `sample-ru.wav`, `sample-de.wav`, `sample-fr.wav`
  and `sample-es.wav`. The run stores `probe_rtf_<id>` and `probe_rss_<id>` in
  `blustroke.xml`, which the Models row shows as `WAV probe`; copy both into
  the entry.
+ Update `docs/android-models.md` with the measurements.

== Acceptance

+ The entry installs, verifies its hashes and transcribes all five fixtures.
+ Probe RTF and peak RSS are recorded in [docs/android-models.md](../docs/android-models.md).
  The entry's `rtf` and `memory` stay unset until the Honor runs it: the
  catalog's numbers are the phone's, and the emulator's rank nothing.
+ The picker shows the 640 MB download before it starts.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- The other 20 languages the model covers; the app has no tags for them.
- The greedy-versus-beam comparison; the offline path does not read the choice
  yet, so it belongs to `honor-the-beam-choice-on-an-offline-nemo-transducer`.
- Fine-tuning.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/assets/languages.txt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/test/java/com/blustroke/app/
- docs/android-models.md

== Risks

- 640 MB download and roughly 1 GB peak RSS; it is the heaviest entry the app
  would ship.
- The 25-language claim must be limited to the five tags the app knows, or the
  picker promises coverage the registry cannot label.
- Beam search is unsafe until the bump lands and unreachable until the offline
  path reads the choice; the family stays greedy-only until both.
- The encoder is 622 MB of the 640 MB total, so a failed download is almost
  always the encoder; the picker's resume path is what makes it retryable.
