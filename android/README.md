# blustroke Android probes

`android/` holds two throwaway probe APKs for the phase-4 STT spike. Both feed a
streaming engine from the microphone (or an on-device WAV) and show live
partials, audio seconds, wall clock, real-time factor, partial-update latency
and peak RSS under the same `BlustrokeProbe` log tag. They are not the shipping
app.

- `app` (`com.blustroke.app`) runs **sherpa-onnx**, the vendored Kotlin API over
  native `.so` files.
- `moonshine` (`com.blustroke.moonshine`) runs **Moonshine Voice** from Maven
  (`ai.moonshine:moonshine-voice:0.1.5`, MIT). It is a separate application
  module, not a product flavor, because both engines package a
  `libonnxruntime.so`; keeping one engine per module avoids a duplicate-native-
  library clash without `pickFirsts`. It is `arm64-v8a` only.
- `proto` is not a probe: it is a plain `kotlin("jvm")` module mirroring the Rust
  `proto` crate's frame codec, US layout and snapshot diff, so the phone can
  build wire frames. It carries no Android plugin and no SDK dependency;
  `just android-test` runs its JVM tests, which read `../proto/testdata/vectors.txt`,
  the same golden corpus as the Rust suite.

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
- `just android-models` reads the tracked catalog
  (`app/src/main/assets/model-catalog.txt`) and downloads the streaming
  zipformer English 2023-06-26 chunk-16-left-64 int8 transducer (encoder +
  joiner int8, decoder float32) and `tokens.txt` into the gitignored `models/`,
  then generates a 16 kHz mono `sample.wav` with espeak-ng + sox. The catalog is
  the single source for the file names, URLs and sha256 pins, so the recipe and
  the in-app download cannot drift; reading it in bash needs no new dependency.
- `just android-push-models` copies the model and WAV to the app's external
  files dir (`/sdcard/Android/data/com.blustroke.app/files/`), where the app
  loads them from `getExternalFilesDir(null)`. They are never in the APK.
- `just android-probe` runs all of the above plus `android-install`.

- `just android-moonshine-models` downloads the Moonshine tiny streaming English
  set (nine quantized `.ort` files, ~74 MiB) from
  `download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21` into the
  gitignored `models/moonshine-tiny-streaming-en/`.
- `just android-push-moonshine-models` copies that set and `sample.wav` to the
  moonshine app's external files dir; `android-install-moonshine` pushes and
  installs its APK (`just android-build` builds both modules), and
  `android-moonshine-probe` chains the three.

## Run

Open the Moonshine app and tap **Start WAV** for the deterministic sample, or
**Start mic** (which requests `RECORD_AUDIO`); the blustroke screen's **Listen**
toggle below runs live dictation. Every run logs one line under the
`BlustrokeProbe` tag:

```
adb logcat -s BlustrokeProbe
```

For a screen-less run, launch with the `autorun` extra; it starts the WAV path
on open. The Moonshine probe also takes `mic` and `seconds`, and the blustroke
screen adds `selftest`, `autolisten` and `download`: the packages differ.

```
adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true
adb shell am start -n com.blustroke.app/.MainActivity --ez autolisten true
adb shell am start -n com.blustroke.app/.MainActivity --ez selftest true
adb shell am start -n com.blustroke.app/.MainActivity --ez download true
adb shell am start -n com.blustroke.moonshine/.MainActivity --ez autorun true
adb shell am start -n com.blustroke.moonshine/.MainActivity --ez autorun true --ez mic true --ei seconds 8
```

`RTF` is wall-clock over audio seconds (below 1 is faster than real time, the
conventional definition); the parenthetical is the reciprocal realtime factor.

## BLE transport

`app` scans for the dongle's service (`b17c9a4e-…-b7e1`), connects with
autoConnect off, discovers the RX characteristic (`…-b7e2`) and writes proto
frames as 20-byte ATT chunks, waiting for each write response. The dongle
accepts a write only from a bonded, encrypted peer, so the first write to an
unbonded dongle is refused; the app then asks the OS to bond, tells the user to
hold SW1 and retries once after the bond. `FrameTransport` and `LinkSession`
carry the chunking and session logic and are covered by `:app`'s JVM unit tests
(`just android-test`). On API 29-30 scanning needs `ACCESS_FINE_LOCATION` and
the system location toggle on; on API 31+ use the
`BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT` runtime prompt. `--ez selftest true`
connects and writes one fixed `hello from the app` snapshot once linked:

```
adb shell am start -n com.blustroke.app/.MainActivity --ez selftest true
```

## Dictation service

`DictationService` runs the microphone and the sherpa recognizer as a
`microphone` foreground service. Tapping **Listen** starts it (requesting
`RECORD_AUDIO` and, from API 33, `POST_NOTIFICATIONS`) and shows a persistent
notification with a Stop action; the recognizer takes about three seconds to
load behind a "starting" state and off the main thread. Live text is coalesced
to at most about ten `Text` snapshots a second, one `Reset` opens the session and
`ReleaseAll` closes it. Tapping **Stop listening** (or the notification action)
releases the mic and recognizer, releases every dongle key and removes the
notification. The service needs the model files in `getExternalFilesDir(null)`
and reports a clear error when they are missing.

On launch the app verifies each catalog file's sha256 there and treats a
partial or corrupt file as missing. A **Download model** action on the warning
area fetches the missing files over HTTPS with a progress line, writes each to
a temporary `.part`, and renames it only after the pin verifies; a failure
leaves a clear error with a **Retry download** action and never a partial file.
The Listen toggle stays disabled until every file verifies, so a fresh install
with network needs no adb (`INTERNET` is the only added permission).
`--ez download true` drives that flow screen-less for testing, and
`just android-push-models` remains the development path. `--ez autolisten
true` starts the service from launch once the model is ready, and **Start WAV**
keeps the deterministic measurement path. The screen itself is one OLED-safe
page: the Listen toggle, the live transcript, a status line
(engine/model/link/bond), pairing steps that follow the link state and the
model warning with its Download/Retry button; the WAV probe sits under a Debug
control.

## Theme

Both apps use one unconditional dark theme, `Theme.Blustroke`
(`android:Theme.Material.NoActionBar`, no AppCompat/Material style). Its
`windowBackground` and bars are pure black (`#FF000000`), and
`android:forceDarkAllowed` is false, so the launch preview has no white flash
and the Honor's OLED pixels stay off. There is no `-night` qualifier: the theme
is dark whatever the phone's own day/night setting is. Partial text is
`#FFEDEDED`, metric text `#FF9E9E9E` and the pairing/model warnings
`#FFFFB74D`, set in the activity so all stay readable on black.

## Licensing

The Kotlin API under `app/src/main/java/com/k2fsa/sherpa/onnx/` is vendored
from [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) at tag
`v1.13.8`, Apache-2.0. The license is kept at
[third_party/sherpa-onnx/LICENSE](third_party/sherpa-onnx/LICENSE).

The `moonshine` module depends on
[`ai.moonshine:moonshine-voice`](https://central.sonatype.com/artifact/ai.moonshine/moonshine-voice)
0.1.5 from Maven Central, MIT. Nothing is vendored there; the coordinates are
recorded under [third_party/moonshine/](third_party/moonshine/).

