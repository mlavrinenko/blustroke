# Build, lint and install the Android app, and fetch the pinned STT payloads
# it runs on. The default shell carries JDK 17, Gradle 9.7.1 and the SDK, so
# every recipe runs bare; module recipes run from the repo root.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Every recipe that talks to a device goes through the resolver, so a phone and
# an emulator attached at once is a clear error rather than a wrong target.
adb := "scripts/android-device.sh adb"

# Every Kotlin source ktlint owns: the app's own package (the vendored sherpa
# API under `com/k2fsa` is disabled in `.editorconfig`), the `:proto` and
# `:moonshine` modules, and the Gradle scripts. Quoted because ktlint expands
# the globs itself; a bare `**` would be a single `*` to the shell.
kotlin_sources := '"android/app/src/main/java/com/blustroke/app/**/*.kt" "android/app/src/test/java/com/blustroke/app/**/*.kt" "android/proto/src/**/*.kt" "android/moonshine/src/**/*.kt" "android/build.gradle.kts" "android/settings.gradle.kts" "android/app/build.gradle.kts" "android/moonshine/build.gradle.kts" "android/proto/build.gradle.kts"'

# The same tree for detekt, which takes one comma-separated --input and does
# not need the Gradle scripts (ktlint owns those).
detekt_sources := "android/app/src/main/java/com/blustroke/app,android/app/src/test/java/com/blustroke/app,android/proto/src,android/moonshine/src"

# --- build, lint and install -------------------------------------------------

# The wrapper fetches Gradle on first run, then AGP 9.4.0 builds against the
# SDK's build-tools 36.

# Assemble the debug APK.
build:
    scripts/gradle.sh assembleDebug

# `:proto` is a plain `kotlin("jvm")` module — no Android plugin, no SDK, no
# device — and its test resources point at `proto/testdata/vectors.txt`, the
# same golden vectors the Rust `proto` suite reads, so the two codecs cannot
# drift. `:app`'s unit tests cover the pure BLE chunking and session logic; the
# test task compiles the app module but needs no device or emulator.

# Run the Kotlin proto codec's and app's JVM tests.
test:
    scripts/gradle.sh :proto:test :app:testDebugUnitTest

# The modules set `allWarningsAsErrors`, so a warning fails here. This is a
# `just check` arm.

# Compile every Kotlin source set.
compile:
    scripts/gradle.sh :proto:compileTestKotlin :app:compileDebugUnitTestKotlin :moonshine:compileDebugKotlin

# Both linters carry their own JRE and run from the default shell, like every
# other `just check` arm.

# Check the Kotlin tree with ktlint and detekt.
lint:
    ktlint {{ kotlin_sources }}
    detekt --build-upon-default-config --config detekt.yml --parallel --jvm-target 17 --input {{ detekt_sources }}

# Fix everything `lint` reports; idempotent, so safe in `fix-check`.
fmt:
    ktlint -F {{ kotlin_sources }}

# The check job runs both arms; this is one command to run them by hand.

# Run the Android gate for app work: the lint plus the compile.
check: lint compile

# --- user-visible text -------------------------------------------------------
# Every string the app shows lives in `app/src/main/res/values/strings.xml`,
# and `ui/LocalizationTest` keeps the locales in step with it. These two
# recipes are the prose half: `labels` writes the review document, and
# `labels-check` is the gate.

# The review document is generated, never edited. It reads the default
# locale's strings.xml and writes var/labels.md, one entry per string with the
# English first and the key beside it, so the whole app's text reads in one
# pass and a correction goes back to the XML.

# Write every user-visible string to var/labels.md for review.
labels:
    scripts/android-labels.py

# Vale reads the English through its HTML reader, which keeps the file's own
# line numbers and drops the comments and the `name` attributes. The Markdown
# reader would read the four-space indent after the first blank line as a code
# block and skip the rest of the file. scripts/check-vale-levels.sh then holds
# every rule of the style at `error`, so no rule can sit at a level no gate
# enforces.

# Check the app's user-visible text with Vale and the level gate.
labels-check:
    vale --no-global --config=.config/vale-ui.ini --output=line android/app/src/main/res/values/strings.xml
    scripts/check-vale-levels.sh

# The install recipes call this first, and it is safe to run by hand.

# Wake the phone, buzz it twice and post a heads-up so a human approves the install.
alert:
    scripts/android-alert.sh

# Push then `pm install` rather than `adb install`: the Honor (BMH-AN10) asks
# for an on-device confirmation, and the streaming form waited without
# returning.

# Install the debug APK on the device `adb devices` reports.
install: separator-native build
    scripts/android-alert.sh
    {{ adb }} push android/app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/blustroke.apk
    {{ adb }} shell pm install -r /data/local/tmp/blustroke.apk
    {{ adb }} shell rm -f /data/local/tmp/blustroke.apk

# `build` assembles both application modules, so the APK is already there;
# push then `pm install` for the same on-device-confirmation reason `install`
# does.

# Install the Moonshine probe APK.
install-moonshine: build
    scripts/android-alert.sh
    {{ adb }} push android/moonshine/build/outputs/apk/debug/moonshine-debug.apk /data/local/tmp/blustroke-moonshine.apk
    {{ adb }} shell pm install -r /data/local/tmp/blustroke-moonshine.apk
    {{ adb }} shell rm -f /data/local/tmp/blustroke-moonshine.apk

# Build the debug APK, boot a project-local x86_64 AVD, walk the three
# destinations into var/screens/<destination>.png, then capture the brand bar's
# model line: model-tip.png (the tooltip with the full name). Needs /dev/kvm;
# the first run creates the AVD under the gitignored var/, cold-boots and saves
# a snapshot, and later runs load it in seconds. Set BLUSTROKE_SCREENS_COLD=1
# to force the cold boot (and rebuild the snapshot). Outside `just check` — the
# PNGs are review evidence, not a gate.

# Render the app headless into review screenshots under var/screens/.
screens: build
    scripts/android-screens.sh

# The AVD lives in the shared state root, so `just land` cannot take it with a
# worktree. Idempotent: an existing AVD is left alone.

# Create the shared x86_64 AVD and print its boot command.
avd:
    scripts/android-avd.sh

# Ctrl-C to stop. Use this when the app says "no dongle": the scan lines show
# whether the phone's radio sees anything at all, before blaming the dongle.

# Follow the app's logcat tags (link, service, probe).
logs:
    {{ adb }} logcat -v time -s BlustrokeProbe BlustrokeLink BlustrokeService BlustrokeDictation

# Show the devices adb sees and whether each is authorized.
devices:
    {{ adb }} devices -l

# --- pinned assets -----------------------------------------------------------
# Every model payload is pinned by URL and sha256. `sherpa` and `models` are
# idempotent: a file already on disk with the recorded hash is left alone, so a
# re-run touches the network only for what is missing or corrupt, and a
# substituted artifact fails the hash check instead of shipping silently. The
# WAV fixtures are generated, never committed.

# sherpa-onnx v2.0.3 Android release. The tarball carries the arm64-v8a .so
# files; the Kotlin API is a separate checkout at the same tag (there is no
# Maven artifact and no AAR in the release).
sherpa_android_url := "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-v2.0.3-android.tar.bz2"
sherpa_android_sha256 := "2a30b222abae6d5cf544df4a1c27944279449c25dbb9c755097189cb45db1df0"
sherpa_tag := "v2.0.3"
sherpa_repo := "https://github.com/k2-fsa/sherpa-onnx.git"

# Android NDK r27d (clang 18, the same line the shipped onnxruntime was built
# with) for the separator JNI shim. The sha256 matches Google's published SHA1
# for android-ndk-r27d-linux.zip; the zip is fetched once into android/.cache.
separator_ndk_url := "https://dl.google.com/android/repository/android-ndk-r27d-linux.zip"
separator_ndk_sha256 := "601246087a682d1944e1e16dd85bc6e49560fe8b6d61255be2829178c8ed15d9"

# Streaming zipformer English 2023-06-26 transducers: the int8 default and the
# fp32 encoder variant. The file names, URLs and sha256 pins live in the
# tracked asset the app also reads
# (android/app/src/main/assets/model-catalog.txt), so this recipe and the
# in-app download cannot drift. The format is `[model <id>]` sections with
# `key value` metadata and `file <role> <name> <sha256> <url>` lines; the
# parser lives in `catalog-files` below. `fetch` still does the idempotent
# pinned fetch.
model_catalog := "android/app/src/main/assets/model-catalog.txt"
models_root := "android/models/sherpa"

# The .so files land in the gitignored app jniLibs; the Kotlin API sources are
# vendored under android/app/src/main/java/com/k2fsa/sherpa/onnx/ and compiled
# by AGP 9.4's built-in Kotlin (no separate AAR build — its Gradle module pins
# an older AGP and the Kotlin Gradle plugin we deliberately do not carry).

# Fetch and vendor the sherpa-onnx Android native libraries and Kotlin API.
sherpa:
    scripts/android-sherpa.sh "{{ sherpa_android_url }}" "{{ sherpa_android_sha256 }}" "{{ sherpa_tag }}" "{{ sherpa_repo }}"

# Build the separator JNI shim with the pinned NDK against the app's own onnxruntime.
separator-native: sherpa
    scripts/android-separator-native.sh "{{ separator_ndk_url }}" "{{ separator_ndk_sha256 }}"

# MODEL is a model id, a diarization bundle id, `all`, or the default `default`
# (the recognizer the app falls back to). A helper for the model recipes, not a
# user-facing command.

# Print the selected catalog entries as `id role name sha256 url` lines.
catalog-files MODEL='default':
    scripts/android-catalog-files.sh "{{ MODEL }}" "{{ model_catalog }}"

# The engine's encoder reads the vocab text, not the binary model, so the
# export is committed under assets/hotwords/; this recipe fetches the pinned
# models (network, like `references`) and re-exports with sherpa's own script,
# so a new model or a sentencepiece bump lands as a reviewable diff. Not a
# check arm: the assets are committed and the export needs network.

# Regenerate committed hotword vocab assets from each catalog entry's bpe.model.
hotwords-vocab: sherpa
    scripts/android-hotwords-vocab.sh "{{ model_catalog }}"

# The android/models/ tree is gitignored; the device-push recipes take the WAV
# fixtures from `samples`. Nothing is bundled in the APK. Fetch a non-default
# entry with `just android model <id>`; MODEL=all fetches every entry (the fp32
# encoder is ~262 MB on its own).

# Fetch the pinned default streaming zipformer int8 model into android/models/.
models:
    scripts/android-models.sh "{{ models_root }}" default

# Separate from `models` so the default install stays small.

# Fetch one named catalog entry (or `all`) into the gitignored android/models/.
model MODEL:
    scripts/android-models.sh "{{ models_root }}" "{{ MODEL }}"

# One fixture per wave-1 language. $TTS_URL points at an OpenAI-compatible
# /v1/audio/speech endpoint (default http://localhost:8086); $TTS_MODEL and
# $TTS_VOICE override the model and voice, and the script picks a per-language
# voice for the default model. Existing fixtures are kept, so a re-run is
# offline once they are on disk. This is the one recipe here that needs a
# server, so it is a dependency of `just android probe`, not of the model
# fetches.

# Generate the 16 kHz mono WAV probe fixtures with the scripts/say.sh TTS generator.
samples:
    nix shell nixpkgs#sox nixpkgs#jq nixpkgs#curl -c scripts/say.sh all

# Moonshine Voice tiny streaming English (34M params), the quantized ONNX
# Runtime (.ort) set the 0.1.5 AAR's native catalog names. Nine files, ~74 MiB
# total; the attention decoder is the optional word-timestamp head. Fetched into
# the gitignored android/models/ and pushed to the Moonshine probe app's
# external files dir, never bundled.
moonshine_base := "https://download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21"
moonshine_dir := "android/models/moonshine-tiny-streaming-en"

# Fetch the pinned Moonshine tiny streaming English model.
moonshine-models:
    scripts/android-moonshine-models.sh "{{ moonshine_base }}" "{{ moonshine_dir }}"

# The app loads models from getExternalFilesDir(null)/models/<id> and picks
# `sample-<tag>.wav` for the active profile's language, so every fixture is
# pushed under its own name.

# Push every fetched catalog model and WAV fixture to the app's external files dir.
push-models: models
    scripts/android-push-models.sh "{{ models_root }}"

# Same contract as `push-models`, different applicationId; the Moonshine probe
# app knows only the English `sample.wav`.

# Push the Moonshine model and sample WAV to the moonshine app's external files dir.
push-moonshine-models: moonshine-models models
    scripts/android-push-moonshine-models.sh "{{ moonshine_dir }}"

# Fetch assets, synthesize the WAV fixtures, build and install the APK, push
# the models and fixtures. Needs a TTS server (see `samples`).

# Fetch, build, install and push everything the app needs, in one command.
probe: sherpa samples models install push-models

# The diarization bundle is opt-in, so `probe` does not fetch it: `just android
# model <bundle-id>` first, then this. The device is measured over the
# synthetic four-voice fixture (en/ru/zh/es), not the per-language samples; set
# DIARIZE_FIXTURE to score another fixture. An optional bundle id selects the
# engine (default: the catalog's default bundle); the caps follow it.

# Measure the diarization bundle on the attached phone headlessly.
diarize-probe *ARGS:
    scripts/android-diarization-probe.sh {{ ARGS }}

# The separator is opt-in too: `just android model sepformer-wsj02mix-int8`
# and `push-models` first, plus `just android samples` for the overlap
# fixture. It scores the word labels inside the separated patches against the
# fixture's source texts, the only ground truth an overlap admits.

# Measure the overlapped-speech separator on the attached phone headlessly.
separator-probe *ARGS:
    scripts/android-separator-probe.sh {{ ARGS }}

# Synthesize a two-voice (man/woman) fixture, drive the app's live diarization
# pass over it in real time and score the colours that appeared while speaking
# and the accurate ones after. Needs the TTS server and a debuggable build.
live-probe *ARGS:
    scripts/android-live-probe.sh {{ ARGS }}

# The re-diarization probe injects a stored session instead of playing one, so
# it needs no fixture playback. MINUTES picks the pass form: a short session
# fits the one-pass RAM gate, a long one runs in windows. It drives the app
# through Sessions -> open -> Listen -> Re-diarize and reports the form, RTF,
# peak RSS and label coverage; see the script header for the prerequisites.

# Measure the whole-session re-diarization on the attached phone headlessly.
rediarize-probe *ARGS:
    scripts/android-rediarize-probe.sh {{ ARGS }}

# Recording drives a real Listen session, so it needs the app installed and
# the fixture pushed. It waits for the service's "mic capture started" line
# before playing, so a slow model load never clips the start of the session.

# Record one live Listen session from a host-played fixture, then list the store.
record-session *ARGS:
    scripts/android-record-session.sh {{ ARGS }}

# List the sessions recorded in the app's private storage.
sessions:
    scripts/android-sessions.sh

# Fetch the model, install and push assets for the Moonshine probe in one command.
moonshine-probe: samples moonshine-models install-moonshine push-moonshine-models
