# Android accuracy A/B

[android/README.md](../android/README.md) covers using the app; this page is
the maintainer's accuracy comparison. The bundled int8 model is weak on
non-native, accented English; the fp32 encoder (`zipformer-en-fp32`) is the
higher-accuracy option. A generated TTS clip is not an accent, so the accented
comparison is a maintainer step and the audio never leaves the device:

1. Fetch and install both models: `just android-models`,
   `just android-model zipformer-en-fp32`, `just android-install`,
   `just android-push-models` (or download fp32 from the in-app picker).
2. Push one accented clip over the existing WAV path, never into the repo:
   `adb push /tmp/accented.wav /sdcard/Android/data/com.blustroke.app/files/sample.wav`
   (16 kHz mono PCM; it overwrites `sample.wav`; the probe resamples linearly).
3. Activate the int8 entry in the picker, run **Run WAV probe** (or
   `--ez autorun true`), and record the transcript and the `BlustrokeProbe`
   metric line.
4. Activate `zipformer-en-fp32`, repeat, and compare the words. For reference,
   the Honor's synthetic sample measured int8 RTF 0.09 / 253 MB peak RSS and
   fp32 RTF 0.14 / 548 MB.
5. Remove the clip from the device when done and re-push the generated sample
   with `just android-push-models`.

The same swap-and-run path measured the multilingual entries: generate the
language clip, push it under its own name
(`adb push android/models/sample-ru.wav /sdcard/Android/data/com.blustroke.app/files/`),
give the active profile that language and run the WAV probe — the probe takes
`sample-<tag>.wav` when it exists, so there is no rename. T-one (Russian,
streaming CTC) measured RTF ~0.18 and ~628 MB peak on its 6.36 s reference
clip; the bilingual zh-en zipformer measured RTF ~0.46 and ~442 MB on the
code-switched `sample-zh-en.wav`, transcribing its Chinese/English mix.
`SherpaSession.finish()` feeds a bounded one-second silence pad before
flushing, so the model's right context drains and the last words survive: the
T-one reference recovered its `давай я жду` tail and the bilingual clip its
closing `句子`, for a measured added Stop cost of ~0.1 s (bilingual) to ~0.2 s
(T-one) of wall time over the same clip without the pad.
