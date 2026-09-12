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
  (`app/src/main/assets/model-catalog.txt`) and downloads the **default**
  entry — the streaming zipformer English 2023-06-26 chunk-16-left-64 int8
  transducer (encoder + joiner int8, decoder float32) and `tokens.txt` — into
  the gitignored `models/sherpa/<id>/`, then generates a 16 kHz mono
  `sample.wav` with espeak-ng + sox. The catalog is the single source for the
  model ids, metadata, file names, URLs and sha256 pins, so the recipe and the
  in-app download cannot drift. A `[model <id>]` section carries a display
  name, size, mode, language and measured RTF/RSS plus `file <role> <name>
  <sha256> <url>` lines; `just android-catalog-files` prints them for the
  recipes. `just android-model <id>` fetches any other entry (`all` for every
  one), e.g. the higher-accuracy fp32 encoder (`zipformer-en-fp32`, ~265 MB).
- `just android-push-models` copies every fetched `models/sherpa/<id>/` and the
  WAV to the app's external files dir
  (`/sdcard/Android/data/com.blustroke.app/files/models/<id>/`), where the app
  loads them from `getExternalFilesDir(null)`. They are never in the APK. The
  app migrates the old flat single-model layout into the default entry's
  directory on first launch, so an upgrade keeps working.
- The app's model picker lists every entry with its size and mode, marks the
  active one, and offers Download / Activate / Delete. The active choice
  survives a restart; deleting the active entry falls back to the bundled
  default; Listen stays disabled until the active entry hashes clean.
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
screen adds `selftest`, `autolisten`, `download` and `sendchord`: the packages
differ.

```
adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true
adb shell am start -n com.blustroke.app/.MainActivity --ez autolisten true
adb shell am start -n com.blustroke.app/.MainActivity --ez selftest true
adb shell am start -n com.blustroke.app/.MainActivity --ez download true
adb shell am start -n com.blustroke.app/.MainActivity --ez sendchord ctrl+enter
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

`DictationService` runs the microphone and recognizer as a `microphone`
foreground service behind a persistent Stop notification (requesting
`RECORD_AUDIO` and, from API 33, `POST_NOTIFICATIONS`). Sending is per segment,
not per transcript: the recognizer closes an utterance on trailing silence or
after `SherpaSession.MAX_SEGMENT_SECONDS` (10 s), and the service types that
segment then sends `Reset`, which clears the dongle's shadow without touching
host text, so a long dictation types forward and only the current segment
corrects itself. A segment stays far under the 1023-byte frame limit; a
pathological overrun is split at a word boundary (logged), never truncated.
**Stop listening** releases the mic, recognizer and every dongle key.

On a link drop the service resends the current segment on reconnect; the
dongle's shadow survives a drop in RAM (an unchanged resend is a no-op) but not
a dongle reboot, so a mid-session reset can retype the current segment.

On launch the app verifies every catalog entry by sha256, one entry per
`getExternalFilesDir(null)/models/<id>` directory, and migrates the old flat
single-model layout into the default entry's directory. The **Models** picker
lists each entry with its size and mode, marks the active one, and offers
**Download**, **Activate** and **Delete**; the choice is stored in
SharedPreferences and survives a restart, and deleting the active entry falls
back to the default. Downloading fetches the missing files over HTTPS with a
progress line, writes each to a temporary `.part`, and renames it only after the
pin verifies; a failure leaves a clear error and never a partial file. The
Listen toggle stays disabled until the active entry verifies, so a fresh install
with network needs no adb (`INTERNET` is the only added permission).
`--ez download true` drives the active entry's flow screen-less for testing, and
`just android-push-models` remains the development path. `--ez autolisten true`
starts the service from launch once the model is ready, and **Start WAV** keeps
the deterministic measurement path. The screen itself is one OLED-safe page: the
Listen toggle, **Send Enter** and **Ctrl+Enter (submit)** chord buttons, the
live transcript, a status line (engine/model/link/bond), pairing steps that
follow the link state, the model picker with its Download/Activate/Delete
actions and the missing-model warning; the WAV probe sits under a Debug
control. A chord goes through the service's live link while listening, or the
screen's own link while stopped; a send or decode failure is a logged line,
never a crash.

## Accuracy A/B (maintainer)

The bundled int8 model is weak on non-native, accented English; the fp32 encoder
(`zipformer-en-fp32`) is the higher-accuracy option. The synthetic espeak-ng
`sample.wav` is out of domain and does not separate the two, so the accented
comparison is a maintainer step and the audio never leaves the device:

1. Fetch and install both models: `just android-models`,
   `just android-model zipformer-en-fp32`, `just android-install`,
   `just android-push-models` (or download fp32 from the in-app picker).
2. Push one accented clip over the existing WAV path, replacing `sample.wav` on
   the device only — never copy it into the repo:
   `adb push /tmp/accented.wav /sdcard/Android/data/com.blustroke.app/files/sample.wav`
   (16 kHz mono PCM; the probe resamples linearly).
3. Activate the int8 entry in the picker, run **Run WAV probe** (or
   `--ez autorun true`), and record the transcript and the `BlustrokeProbe`
   metric line.
4. Activate `zipformer-en-fp32`, repeat, and compare the words. For reference,
   the Honor's synthetic sample measured int8 RTF 0.09 / 253 MB peak RSS and
   fp32 RTF 0.14 / 548 MB.
5. Remove the clip from the device when done and re-push the generated sample
   with `just android-push-models`.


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

