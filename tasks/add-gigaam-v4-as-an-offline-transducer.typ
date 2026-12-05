#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add GigaAM v4 as an offline transducer",
  priority: 3,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF and RSS still pending],
  links: depends-on("spike-the-2026-stt-model-landscape.typ")[the shortlist]
    + related("add-parakeet-tdt-0-6b-v3.typ")[reuses the family arm]
    + related("bump-sherpa-onnx-to-2-0-3.typ")[the engine fixes]
    + related("honor-the-beam-choice-on-an-offline-nemo-transducer.typ")[beam, after the bump],
)

== AS-IS

The catalog has no offline transducer. `ModelFamily.TRANSDUCER` is the
streaming zipformer, and `offlineModelConfig` refuses it, so a NeMo transducer
package cannot be selected at all. GigaAM v4 (SberDevices, MIT) is the best
Russian model available and covers English too: `v4_rnnt` with the e2e head
gives punctuation, casing and digits, and sherpa-onnx ships it as
`sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28`, 236 MB of
files.

The pinned engine already runs it, and that was read in the v1.13.8 source
rather than assumed. The encoder's ONNX metadata carries
`model_type=EncDecRNNTBPEModel`, which the recognizer dispatches to the NeMo
transducer impl — but only after `offline-recognizer.cc` warns `Invalid
model_type` and loads the model to read it, so the arm sets `modelType`
explicitly. `PostInit` in
`offline-recognizer-transducer-nemo-impl.h` then reads `IsGigaAM()` — the
encoder's `is_giga_am=1` — and overrides the feature config to `feature_dim
64`, `low_freq 0`, `high_freq 8000`, `hann`, `preemph_coeff 0`,
`remove_dc_offset false` and `round_to_power_of_two false` (GigaAM's n_fft is
400). The app's hardcoded 80 is replaced before the first stream exists, so no
new catalog key is needed — the family arm carries the rest.

== TO-BE

`gigaam-v4-ru-en` is a catalog entry a user can download, activate and dictate
with, in Russian and English, with punctuation and casing. It is the first
`nemo-transducer` entry, so the family arm lands here and Parakeet reuses it.

== Plan

+ Add `ModelFamily.NEMO_TRANSDUCER("nemo-transducer")`: `streaming = false`,
  `canBeam = false` (the offline path does not read the beam choice yet; that
  is `honor-the-beam-choice-on-an-offline-nemo-transducer`), a `parse` token,
  and an `offlineModelConfig` arm building
  `OfflineTransducerModelConfig(encoder, decoder, joiner)` plus `tokens` and
  `modelType = "nemo_transducer"`, which is what the vendored
  `OfflineRecognizer.kt` example sets for both GigaAM and Parakeet; without it
  the recognizer warns and loads the model once to read its type.
  `ModelFamily` is matched exhaustively in four places, so the same change
  touches `streaming` and `canBeam` in `ModelCatalog.kt`, `offlineModelConfig`
  in `OfflineSession.kt`, and the offline error arm of
  `SherpaSession.modelConfig`.
+ Add the catalog entry with the pinned files: `name GigaAM v4 ru-en`,
  `encoder.int8.onnx`
  `fb46dc31e87e4984dae9a2505dceb2cb9bf7b45dc12992dd09425dc0a773ce9d`,
  `decoder.onnx`
  `af4b2b18119edd8886f7f1707e425fdf6d33b04fecee10694946c097b75073d2`,
  `joiner.onnx`
  `5dd00da87105cefba92ee239a04d6e1fdb8b22c3e8240223aa435da732828aee`,
  `tokens.txt`
  `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923` and the
  shared `silero_vad.onnx`, all from
  `huggingface.co/csukuangfj/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28`;
  `mode offline`, `family nemo-transducer`, `languages ru en`, `size 236`.
  The three ONNX digests are the repo's LFS oids; `tokens.txt` is not LFS, so
  it went in as `unpinned` and the fetch printed
  `4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923`, which
  the entry now pins. Add `nemo-transducer` to the header's `family` list,
  which is already missing `qwen3-asr`.
+ Add the JVM tests: the catalog parses the entry, and `offlineModelConfig`
  wires the three roles and the tokens.
+ Fetch and install: `just android model gigaam-v4-ru-en`, `just android
  install`, `just android push-models`. The fixtures are already on disk;
  `just android samples` regenerates them and needs the TTS server. The fetch
  is done and all five pins verified. The install ran on the x86_64 AVD, not
  the Honor: the pinned tarball ships x86_64 libraries, so copying them into
  the gitignored `jniLibs/x86_64/` gives the emulator the same engine. The
  push needs a `chmod -R 777` on `files/models` afterwards, because `adb shell
  mkdir` creates those directories as `shell:ext_data_rw` and the app is not
  in that group, so every file reads as missing.
+ Measure with the WAV probe: activate the entry in the picker, then
  `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample-ru.wav`,
  and again with `sample.wav`. The run stores `probe_rtf_<id>` and
  `probe_rss_<id>` in `blustroke.xml`, which the Models row shows as `WAV
  probe`; copy both into the entry. Done on the emulator for the transcript;
  its numbers are the emulator's and do not go in the entry.
+ Run one live Listen session with the entry active and record
  `measured_rtf_<id>` and `measured_rss_<id>` the same way. Pending: needs the
  Honor, and the owner has deferred every RTF and RSS measurement.
+ Compare the Russian transcript against `t-one-ru` on the same fixture and
  write the difference into `docs/android-models.md`.

== Acceptance

+ The entry installs, verifies its hashes and transcribes the Russian and
  English fixtures, with punctuation and casing. Verified on the x86_64 AVD;
  the Honor run is pending.
+ Probe RTF, peak RSS and the live RTF are recorded in the catalog entry.
  Deferred by the owner; the emulator's numbers do not transfer.
+ The Russian transcript beats `t-one-ru` on the same fixture, or the doc says
  why it does not.
+ The entry's catalog comment says that `CaseNormalizer` flattens the e2e
  head's casing to sentence case, which is the app's rule for every engine.
+ `just android check`, `just android test` and `just fix-check` are green.

== Non-goals

- Beam search for the new family; that is
  `honor-the-beam-choice-on-an-offline-nemo-transducer`.
- GigaAM's streaming export (160/320/640 ms); this is the offline e2e head.
- Teaching `CaseNormalizer` to keep a model's casing. It lowercases every
  engine on purpose, so a model switch cannot reintroduce all caps.
- Fine-tuning.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/OfflineSession.kt
- android/app/src/main/java/com/blustroke/app/SherpaSession.kt
- android/app/src/test/java/com/blustroke/app/
- docs/android-models.md

== Risks

- The 236 MB download is smaller than the Whisper small entry, but the peak
  RSS is unmeasured: a 220M encoder plus an RNNT decoder should land near
  800 MB–1 GB. The row shows `~0 MB RAM` until the probe records `memory`, so
  the estimate reaches the picker from the second run on.
- The package is an unofficial conversion of the upstream checkpoint, not a
  SberDevices export. The pins are what make it reproducible and the weights
  stay MIT; a re-export would need new pins, not new code.
- The decoder and joiner are fp32 while the encoder is int8; that is the
  package's shape, not a mistake, and the size reflects it.
- `CaseNormalizer` lowercases the result, so the e2e head's casing reaches the
  transcript as sentence case. Punctuation and digits survive, and command
  matching lowercases anyway, so this is a recorded trade rather than a bug.
