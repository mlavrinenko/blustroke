# blustroke Android

`android/app` (`com.blustroke.app`) is the shipping app: offline streaming
sherpa-onnx, a `microphone` foreground service, model catalog with in-app
download, BLE link and pairing help, and Send controls. `android/moonshine`
(`com.blustroke.moonshine`) is the phase-4 Moonshine probe, a separate module
because both engines bundle a `libonnxruntime.so`.

- `app` (`com.blustroke.app`) runs **sherpa-onnx**, the vendored Kotlin API over
  native `.so` files.
- `moonshine` (`com.blustroke.moonshine`) runs **Moonshine Voice** from Maven
  (`ai.moonshine:moonshine-voice:0.1.5`, MIT) as a separate application module,
  not a product flavor: both engines package a `libonnxruntime.so`, and one
  module per engine avoids the clash without `pickFirsts`; it is `arm64-v8a`.
- `proto` is not a probe: it is a plain `kotlin("jvm")` module mirroring the Rust
  `proto` crate's frame codec, layout tables and diff engine, so the phone can
  build wire frames and plan non-US strokes. It carries no Android plugin and no
  SDK dependency;
  `just android-test` runs its JVM tests, which read `../proto/testdata/vectors.txt`,
  the same golden corpus as the Rust suite.

## Fetch the assets

Every payload is pinned by URL and sha256; nothing large is committed. The
recipes are idempotent — a file whose recorded hash already matches is left
alone.

- `just android-sherpa` downloads the pinned v1.13.8 Android tarball
  (sha256 `2ff63469…b4f44`), extracts the arm64-v8a `.so` files into the
  gitignored `app/src/main/jniLibs/arm64-v8a/`, and vendors the kotlin-api at
  tag `v1.13.8` into `app/src/main/java/com/k2fsa/sherpa/onnx/`. It is plain
  Kotlin (`AssetManager`/`Log` only), so AGP's built-in Kotlin compiles it; the
  `SherpaOnnxAar` module is unused (older AGP, and we carry no Kotlin plugin).
- `just android-models` reads the tracked catalog (`app/src/main/assets/model-
  catalog.txt`) and downloads the **default** entry — the 2023-06-26
  chunk-16-left-64 int8 zipformer (encoder + joiner int8, decoder float32) and
  `tokens.txt` — into `models/sherpa/<id>/`, then generates the WAV probe
  fixtures (below). The catalog is the single source for model ids, file names,
  URLs and sha256 pins, so the recipe and the in-app download cannot drift; its
  header documents every key, and `just android-model <id>` fetches any other
  entry (the fp32 encoder `zipformer-en-fp32`, ~265 MB, or a 2-pass offline
  model).
- `just android-samples` synthesizes the WAV probe fixtures through
  `scripts/say.sh`, which POSTs each audited text to an OpenAI-compatible
  `/v1/audio/speech` endpoint and resamples the answer to 16 kHz mono 16-bit
  PCM: `sample.wav` (en), `sample-ru.wav`, `sample-de.wav`, `sample-fr.wav`,
  `sample-es.wav` and the code-switched `sample-zh-en.wav` (the zh-en model is
  measured on it). The endpoint defaults to `http://localhost:8086` and is
  overridden with `$TTS_URL`; `$TTS_MODEL` and `$TTS_VOICE` override the model
  and voice, and the script's `text_for`/`file_for`/`voice_for` tables carry
  the texts, names and per-language voice picks for the default model. Copy
  `.env.example` to `.env` (gitignored; `.envrc` and `scripts/say.sh` both load
  it). The fixtures are synthetic and uncommitted; `android-probe` calls this
  recipe, the model fetches stay offline beside it, and an existing fixture is
  kept.
- The language registry (`app/src/main/assets/languages.txt`) is the only place
  a tag-to-display-name mapping lives, so adding a language is a data change.
  `ModelCatalog.load` fails when a model names a tag it does not list, and the
  picker and Settings derive their labels and mixing notes from it, so no
  Kotlin `when` lives beside the data. The shipped catalog has the English pair,
  the focused Russian `t-one-ru` (streaming T-one CTC, RTF ~0.18, ~628 MB) and
  the multilingual `zipformer-zh-en-int8` (Chinese + English, freely mixed,
  RTF ~0.46, ~442 MB). The offline 2-pass models live in the same catalog; the
  mode is documented in [docs/android-two-pass.md](../docs/android-two-pass.md).
- The host layout registry (`proto/src/main/resources/layouts.txt`) is generated
  by `just layouts` from `scripts/layouts.tsv`: each row names an XKB layout and
  its display name, and the generator writes the reverse map — code point to
  HID scancode and modifier byte — for us, ru, de, fr and es. The `:proto`
  module owns the asset as a classpath resource, so its `UsEnglish` mirror and
  the app's `LayoutCatalog` read the same bytes; the device editor offers every
  listed layout and adding one is a data change, never a Kotlin table. The rows
  are pinned against `scripts/layout-chords.tsv`, and `just check`'s
  `layouts-check` arm regenerates and fails when the committed asset drifts. The
  shared golden vectors then pin the generated `us` section against the Rust
  table the firmware compiles in.
- `just android-push-models` copies every fetched `models/sherpa/<id>/` and every
  generated fixture to the app's external files dir
  (`/sdcard/Android/data/com.blustroke.app/files/models/<id>/`), where the app
  loads them from `getExternalFilesDir(null)`; they are never in the APK, and
  the old flat single-model layout migrates into the default entry on launch.
- The Models screen is one row per entry — name, languages, a Download /
  Retry / Activate control or a transfer percentage — that unfolds size, mode,
  RTF, RAM, the coverage note, a confirmed Delete and, offline, the second-pass
  switch; the header's (i) holds guidance. Activating asks which device uses
  it: full-coverage first, the rest dimmed with their missed languages, a
  dimmed pick asking again. With no device a focused model creates and activates
  one, a multilingual one prefills the editor, and the second pass is a global
  switch refused, with its reason, when it cannot cover dictation.
- Settings -> Devices is one compact row per computer: a name, the host OS
  when it is not Linux, the host-layout cycle and the languages it derives
  (us gives English, ru Russian, …), a tap to edit, a trailing Use control
  (a check badge when active) and copy/delete behind an overflow; the sheet
  holds name, the host OS, layouts and the switch hotkey behind (i) icons.
  The host OS picks the per-OS table when one ships; Linux is verified. The active device is remembered across restarts,
  drives the typing plan, and switching it — or reordering the cycle or
  changing the hotkey — restarts a live session; a rename or another device's
  edit does not interrupt dictation. Devices are pure user content: a fresh
  install has none and dictates with the global model choice (the catalog
  default when unset) and US English, and only the activation flow creates
  one. The dongle cannot see the host it is plugged into (USB HID carries no
  identity), so the pick is manual; an explicit pick wins, otherwise the
  best-covering entry does, with the catalog default covering the rest.
- A device's segments are planned on the phone across its layout cycle: runs
  of one layout are typed as `0x05` key presses (AltGr included — protocol 2
  carries every modifier bit) with the switch hotkey between runs, so a
  mixed-script phrase types intact and the tracker knows the host's layout. A
  US-typeable run keeps the dongle-side snapshot diff, which heals a text frame
  lost in flight; the phone path advances optimistically and a stroke lost
  there is not repeated. A character no listed layout can type is reported,
  never silently mistyped. Settings -> Keyboard layouts builds a user layout as
  a character-to-key table on a drawn keyboard; built-ins stay read-only and a
  device still resolves when the layout it names is gone.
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
screen adds `selftest`, `autolisten`, `download`, `sendchord` and `twopass`:
the packages differ.

```
adb shell am start -n com.blustroke.app/.MainActivity --ez autorun true
adb shell am start -n com.blustroke.app/.MainActivity --ez autolisten true
adb shell am start -n com.blustroke.app/.MainActivity --ez selftest true
adb shell am start -n com.blustroke.app/.MainActivity --ez download true
adb shell am start -n com.blustroke.app/.MainActivity --es sendchord ctrl+enter
adb shell 'am start -n com.blustroke.app/.MainActivity --es sendcommand "do send now"'
adb shell am start -n com.blustroke.moonshine/.MainActivity --ez autorun true
adb shell am start -n com.blustroke.moonshine/.MainActivity --ez autorun true --ez mic true --ei seconds 8
```

Quote the whole device command: `adb shell` splits on spaces, so a multi-word
`sendcommand` phrase reaches the app as only its first word. It types the phrase
as a `Text` snapshot, then runs the same matching and plan a live partial would;
`sendchord` presses once, so rerun it while the assistant is still generating.

`RTF` is wall-clock over audio seconds (below 1 is faster than real time); the
parenthetical is its reciprocal. Install recipes run `just android-alert`
first: it wakes the phone, buzzes twice and posts a heads-up so you are at the
device for the install prompt.

## BLE transport

`app` scans for the dongle's service (`b17c9a4e-…-b7e1`), connects with
autoConnect off, discovers the RX characteristic (`…-b7e2`) and writes proto
frames as 20-byte ATT chunks, waiting for each write response. The dongle
accepts a write only from a bonded, encrypted peer. The app subscribes to
the pairing-state characteristic (`…-b7e4`, read+notify) and drives the
Pair flow: arm on `…-b7e5`, hold SW1 to open the window, one `createBond()`
while it is open, "linked" only after the dongle reports bonded and serves
a probe write. Every wait has a deadline — no sleeps, no bond retries; a
stale one-sided record points at system Bluetooth settings.
`FrameTransport`/`LinkSession` carry the chunking and session logic, covered by
`:app`'s tests (`just android-test`); API 29-30 needs `ACCESS_FINE_LOCATION`
and the location toggle, API 31+ `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`.

After discovery the app reads the read-only version characteristic
(`b17c9a4e-…-b7e3`, no bond needed): a missing, short or undecodable value
counts as `0`; `>= 1` chords, `>= 3` Forget, `>= 4` pairing.

## Dictation service

`DictationService` runs the microphone and recognizer as a `microphone`
foreground service behind a persistent Stop notification (requesting
`RECORD_AUDIO` and, from API 33, `POST_NOTIFICATIONS`). Sending is per segment,
not per transcript: the recognizer closes an utterance on trailing silence or
after `SherpaSession.MAX_SEGMENT_SECONDS` (10 s), and the service types that
segment then sends `Reset`, which clears the dongle's shadow without touching
host text, so a long dictation types forward and only the current segment
corrects itself. The uppercase English tokenizer's result is lowercased and
sentence-cased once by the pure `CaseNormalizer`, so transcript and wire agree.
A segment stays far under the 1023-byte frame limit; a pathological overrun is
split at a word boundary (logged), never truncated. With the second pass
on, the endpoint also hands the audio to an offline model that rewrites
the typed draft through the dongle's snapshot diff; a late rewrite is dropped,
not crossed into the next utterance, and a command's segment is not re-run.
**Stop listening** releases the mic, recognizer and every dongle key. The
overflow menu carries **Copy transcript**, **Save transcript**, **Clear
transcript** and **Delete last phrase**. Clear empties the transcript and
starts a fresh session without stopping dictation: it resets the recognizer
and sends `ReleaseAll` + `Reset` over the live link, so the dongle's shadow
clears and no key stays held while host text is untouched — `Reset` clears
only the dongle's shadow. Delete last phrase removes the current phrase: the
dongle backspaces the segment it typed, the recognizer discards it and the
transcript drops it, while earlier text is kept; a failed delete is logged
and leaves the phrase intact. Every destination's brand row names the active
device after an `@`, the model pair on a smaller line below it.

While the service keeps running, a link drop resends the current segment when
the link returns; the dongle's shadow survives a RAM drop, not a reboot.
**Reconnect** rebuilds the link and recognizer without losing the transcript:
the text is re-seeded as committed and the queues dropped, so the host is not
retyped. A **Clear**, or a device or model switch, starts a fresh transcript.

On launch the app verifies every catalog entry by sha256, one entry per
`getExternalFilesDir(null)/models/<id>` directory. Downloading fetches the
missing files over HTTPS with a progress line, writes each to a temporary
`.part`, and renames it only after the pin verifies; a failure leaves a clear
error and never a partial file. The Listen toggle stays disabled until the
active entry verifies, so a fresh install with network needs no adb
(`INTERNET` is the only added permission).
`--ez download true` drives the active entry's flow screen-less for testing, and
`just android-push-models` remains the development path. `--ez autolisten true`
starts the service from launch once the model is ready, and **Start WAV** keeps
`just android-push-models` remains the development path. `--ez autolisten true`
starts the service from launch once the model is ready, and **Start WAV** keeps
the deterministic measurement path. The Dictate screen is a Compose page with
the status chip, a fixed-width Listen button whose Starting verb fills from the
measured RAM climb against the catalog's peak RSS (`StartupProgress`), one
overflow menu holding Copy, Save, Clear and Undo, the follow/jump transcript,
the metrics sheet and the keycap toolbar: a scrollable Enter/Tab/Shift/Ctrl/Caps
row with sticky Shift and Ctrl (tap for the next key, double-tap to keep on),
Caps sending the host toggle `0x39` behind a best-effort CAPS ON badge, and an
`i` button whose tooltip, on hold, opens an edit mode (reorder, add, remove;
the set persists). The add list offers every registry entry, so a custom
Settings -> Keys key joins the bar, its fixed modifiers folded into the sticky
bits; an off-default usage needs a reflash (`just flash`), and the registry
still gates the send. Each configured text command is also a labelled,
secondary-tinted keycap: tapping it plays the command's steps with no trigger
text and without touching the dictation shadow, kept in the persisted order as
an `@command-N` reference dropped at load when the command was deleted. Sends
go through the service's live link while listening, else the screen's own.

## Device checks (maintainer)

The accuracy and multilingual device procedures are in
[docs/android-accuracy.md](../docs/android-accuracy.md). For the layout and
language host checks, `just android-device-fixtures` seeds the tracked
`fixtures/devices.txt` (US, Russian, bilingual) onto a current debug build.

`just android-screens` renders the app with no phone: it builds the debug APK,
boots a project-local x86_64 AVD headless (`var/android/`, gitignored),
installs, dismisses the first-run pairing overlay, walks Dictate, Models and
Settings and writes `var/screens/<destination>.png`. It needs `/dev/kvm`, shuts
the emulator down on exit, and the fresh AVD's Models screen shows the download
state; the SwiftShader render is layout evidence, not colour truth.

## Theme, Settings and logs

`app` is a Compose shell over Dictate, Models and Settings. Settings is a short
list of sections — Pairing, Appearance, Language, Keys, Commands, Logs, Debug and
About — and tapping a row opens that subject alone, with the back gesture or the
header's Back returning to the list; `ui/settings/SettingsNav.kt` owns the
registry and the pure navigation, so a new section is one enum value and one
`when` arm. Pairing holds Pair, Forget, the SW1 steps and the old-firmware
warning; Appearance holds the dark (the default), light and custom palette
editor, whose semantic tokens are one Kotlin file (`ui/DesignTokens.kt`) and
whose custom values are contrast-checked; Keys adds, edits and deletes custom
registry entries (label, hex usage ID, Ctrl/Shift/Alt) beside the fixed
defaults; Commands holds the trigger list, two global wrapper words and the
pick-a-key step editor (a trigger phrase plus ordered steps with Ctrl/Shift/Alt
toggles and an optional per-step pause, each command enabled or disabled); Logs
is the in-app `LogBus`
ring that never carries a bond, an address or transcript text; Debug owns the
WAV probe; About states the version, the engine and the active model's
language. A command fires when its words trail the recognized text: matching is
case- and punctuation-insensitive over whole words, the longer trigger wins a
suffix tie, and the trigger is removed from the snapshot so the dongle's diff
backspaces it before the `0x05` steps play. A revision that rewrites the fired
text never fires again; an endpoint or Clear starts fresh. Optional global
pre-word and post-word wrap a command into one phrase with per-command opt-outs.
The launch window stays black (`Theme.Blustroke`) with `forceDarkAllowed` false,
so the OLED stays off; Moonshine keeps its own dark screen.

Language holds the per-app locale: `LocaleManager` on Android 13+ and, below,
a stored tag applied through `MainActivity.attachBaseContext`, so switching
re-creates the activity with the chosen `values-ru/` or `values-zh-rCN/`
resources. `ui/LocalizationTest` guards the extraction — locale key and
placeholder parity, and no hard-coded label.

## Licensing

The Kotlin API under `app/src/main/java/com/k2fsa/sherpa/onnx/` is vendored
from [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) at tag
`v1.13.8`, Apache-2.0. The license is kept at
[third_party/sherpa-onnx/LICENSE](third_party/sherpa-onnx/LICENSE).

The `moonshine` module depends on
[`ai.moonshine:moonshine-voice`](https://central.sonatype.com/artifact/ai.moonshine/moonshine-voice)
0.1.5 from Maven Central, MIT. Nothing is vendored there; the coordinates are
recorded under [third_party/moonshine/](third_party/moonshine/).
