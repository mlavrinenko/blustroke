# blustroke Android probe

`com.blustroke.app` is a throwaway probe for the phase-4 STT spike: it feeds a
sherpa-onnx streaming zipformer transducer from the microphone (or a bundled-
on-device WAV) and shows live partials, audio seconds, wall clock, real-time
factor, partial-update latency and peak RSS. It is not the shipping app.

## Fetch the assets

Every payload is pinned by URL and sha256; nothing large is committed. The
recipes are idempotent — a file whose recorded hash already matches is left
alone.

- `just android-sherpa` downloads `sherpa-onnx-v1.13.8-android.tar.bz2`
  (sha256 `2ff63469…b4f44`), extracts the arm64-v8a `.so` files into the
  gitignored `app/src/main/jniLibs/arm64-v8a/`, checks out the kotlin-api at
  tag `v1.13.8`, and vendors those sources into
  `app/src/main/java/com/k2fsa/sherpa/onnx/`. The Kotlin API is plain Kotlin
  (`AssetManager` and `Log` only), so AGP 9.4's built-in Kotlin compiles it
  directly; the `SherpaOnnxAar` module is not used because it pins an older
  AGP and the Kotlin Gradle plugin we deliberately do not carry.
- `just android-models` downloads the streaming zipformer English 2023-06-26
  chunk-16-left-64 int8 transducer (encoder + joiner int8, decoder float32)
  and `tokens.txt` into the gitignored `models/`, and generates a 16 kHz mono
  `sample.wav` with espeak-ng + sox.
- `just android-push-models` copies the model and WAV to the app's external
  files dir (`/sdcard/Android/data/com.blustroke.app/files/`), where the app
  loads them from `getExternalFilesDir(null)`. They are never in the APK.
- `just android-probe` runs all of the above plus `android-install`.

## Run

Open the app and tap **Start WAV** for the deterministic sample, or **Start
mic** (which requests `RECORD_AUDIO`). Every run logs one line under the
`BlustrokeProbe` tag:

```
adb logcat -s BlustrokeProbe
```

For a screen-less run, launch with the `autorun` extra; it starts the WAV path
on open:

```
adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true
```

`RTF` is wall-clock over audio seconds (below 1 is faster than real time, the
conventional definition); the parenthetical is the reciprocal realtime factor.

## Licensing

The Kotlin API under `app/src/main/java/com/k2fsa/sherpa/onnx/` is vendored
from [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) at tag
`v1.13.8`, Apache-2.0. The license is kept at
[third_party/sherpa-onnx/LICENSE](third_party/sherpa-onnx/LICENSE).
