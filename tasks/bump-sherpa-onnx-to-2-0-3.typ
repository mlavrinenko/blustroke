#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Bump sherpa-onnx to 2.0.3",
  priority: 4,
  tags: ("android", "stt"),
  status: done(2026, 12, 5)[emulator-verified; Honor RTF and RSS still pending],
  links: related("add-parakeet-tdt-0-6b-v3.typ")[the accuracy flagship]
    + related("add-gigaam-v4-as-an-offline-transducer.typ")[the first NeMo transducer]
    + related("honor-the-beam-choice-on-an-offline-nemo-transducer.typ")[what the TDT fix needs],
)

== AS-IS

The app pins sherpa-onnx v1.13.8 (2026-09-10) in three values in
[.just/android.just](../.just/android.just): the Android tarball URL, its
sha256 and `sherpa_tag`, which `scripts/android-sherpa.sh` uses to vendor the
Kotlin API. Upstream is at v2.0.3 (2026-11-22). The vendored API is
byte-identical to upstream at v1.13.8. The v2.0.3 diff is larger than the
release notes suggest: seven new files (the forced aligner, its config,
options and result, two alignment types, and the diacritizer), a `words` field
on the result, `OfflineCtcFstDecoderConfig`, `qnnConfig` on three more configs,
`htpPerfMode` on `QnnConfig`, VoxLock on the denoiser, a `lang()` accessor and
pre-phonemized input on TTS, and one signature change that reaches the app:
`SpeechSegment.start` widens from `Int` to `Long`. The fixes it buys are the
ones the 2026 families need — the
moonshine v2 attention mask, byte-level-BPE character loss in the Cohere
recognizer, `modified_beam_search` dropping speech for NeMo TDT (that one
landed in v2.0.2, confirmed by the decoder file growing from 16 KB to 20 KB
there; the app's offline path does not read the beam choice yet, so that fix
only reaches it through `honor-the-beam-choice-on-an-offline-nemo-transducer`),
hotwords for streaming NeMo transducers, and NeMo's additive log-zero mel
guard. The catalog's `moonshine-base-en-v2` entry predates the mask fix.

== TO-BE

The app builds against v2.0.3, the vendored API matches the tag, and the
entries whose behavior the fixes touch are re-measured. The bump is its own
change so a regression is attributable to the engine, not to a new model.

== Plan

+ Bump the three pins: `sherpa_android_url` to
  `https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-v2.0.3-android.tar.bz2`,
  `sherpa_android_sha256` to
  `2a30b222abae6d5cf544df4a1c27944279449c25dbb9c755097189cb45db1df0` (from the
  release's `checksum.txt`; re-derive it if the download refuses), and
  `sherpa_tag` to `v2.0.3`.
+ Run `just android sherpa` and review the vendored tree's `git diff`; the
  expected change is the list above and nothing else. `SpeechSegment.start`
  widening to `Long` is the one edit the app needs: `CapSpeechDetector.base`
  and `SpeechSegmenter`'s span arithmetic follow it.
+ Run `just android compile`, `just android lint` and `just android test`.
+ Re-run the WAV probe on the default zipformer, `moonshine-base-en-v2`,
  `qwen3-asr-0.6b`, `gigaam-v4-ru-en` and `t-one-ru`, and compare against the
  recorded numbers. Activate each entry in the picker, then
  `adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true --es wavfile sample.wav`;
  the run stores `probe_rtf_<id>` and `probe_rss_<id>` in `blustroke.xml`.
+ On the emulator, copy the tarball's `jniLibs/x86_64/*.so` into
  `android/app/src/main/jniLibs/x86_64/` (gitignored): `just android sherpa`
  vendors arm64 only, and the AVD is x86_64, so without them the recognizer
  fails to load.
+ Update the pinned stack in [ROADMAP.md](../ROADMAP.md) and the vendoring note
  in [android/README.md](../android/README.md).

== Acceptance

+ The app builds and the probe runs against the new `.so`.
+ The moonshine v2 entry's transcript and RTF are re-measured and recorded.
+ The vendored tree's `git diff` is the expected API changes and nothing else.
+ `just check`, `just android test` and `just fix-check` are green.

== Non-goals

- Adopting a new family in the same change; each 2026 model is its own task
  under `tasks/add-*`.
- Moving to the AAR or the Maven artifact; the tarball keeps the vendored
  Kotlin API and the `.so` files in step.

== Files

- .just/android.just
- scripts/android-sherpa.sh
- android/app/src/main/java/com/k2fsa/sherpa/onnx/
- android/app/src/main/jniLibs/arm64-v8a/ (gitignored; the recipe writes it)
- android/third_party/sherpa-onnx/LICENSE
- ROADMAP.md
- android/README.md

== Risks

- The `.so` grows between majors; the APK size and the first-start cost move
  with it.
- A behavior change in a family the app already ships would show up as a
  transcript diff, not a build error, so the probe comparison is the gate.
- The vendored API is upstream code; a local patch would drift from the tag, so
  the diff must stay empty.
