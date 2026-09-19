# Build, lint and install the Android app, and fetch the pinned STT payloads
# it runs on. The default shell carries JDK 17, Gradle 9.7.1 and the SDK, so
# every recipe runs bare; module recipes run from the repo root.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Every Kotlin source ktlint owns: the app's own package (the vendored sherpa
# API under `com/k2fsa` is disabled in `.editorconfig`), the `:proto` and
# `:moonshine` modules, and the Gradle scripts. Quoted because ktlint expands
# the globs itself; a bare `**` would be a single `*` to the shell.
kotlin_sources := '"android/app/src/main/java/com/blustroke/app/**/*.kt" "android/app/src/test/java/com/blustroke/app/**/*.kt" "android/proto/src/**/*.kt" "android/moonshine/src/**/*.kt" "android/build.gradle.kts" "android/settings.gradle.kts" "android/app/build.gradle.kts" "android/moonshine/build.gradle.kts" "android/proto/build.gradle.kts"'

# The same tree for detekt, which takes one comma-separated --input and does
# not need the Gradle scripts (ktlint owns those).
detekt_sources := "android/app/src/main/java/com/blustroke/app,android/app/src/test/java/com/blustroke/app,android/proto/src,android/moonshine/src"

# --- build, lint and install -------------------------------------------------

# Assemble the debug APK. The wrapper fetches Gradle on first run, then AGP
# 9.4.0 builds against the SDK's build-tools 36.
build:
    scripts/gradle.sh assembleDebug

# Run the Kotlin proto codec's and app's JVM tests. `:proto` is a plain
# `kotlin("jvm")` module — no Android plugin, no SDK, no device — and its test
# resources point at `proto/testdata/vectors.txt`, the same golden vectors the
# Rust `proto` suite reads, so the two codecs cannot drift. `:app`'s unit
# tests cover the pure BLE chunking and session logic; the test task compiles
# the app module but needs no device or emulator.
test:
    scripts/gradle.sh :proto:test :app:testDebugUnitTest

# Compile every Kotlin source set. The modules set `allWarningsAsErrors`, so a
# warning fails here. This is a `just check` arm.
compile:
    scripts/gradle.sh :proto:compileTestKotlin :app:compileDebugUnitTestKotlin :moonshine:compileDebugKotlin

# Check the Kotlin tree with ktlint and detekt. Both linters carry their own
# JRE and run from the default shell, like every other `just check` arm.
lint:
    ktlint {{ kotlin_sources }}
    detekt --build-upon-default-config --config detekt.yml --parallel --jvm-target 17 --input {{ detekt_sources }}

# Fix everything `lint` reports; idempotent, so safe in `fix-check`.
fmt:
    ktlint -F {{ kotlin_sources }}

# The Android gate for app work: the lint plus the compile. The check job runs
# both arms; this is one command to run them by hand.
check: lint compile

# Wake the phone, buzz it twice and post a heads-up so a human is at hand to
# approve the install that follows. The install recipes call this first, and
# it is safe to run by hand.
alert:
    scripts/android-alert.sh

# Install the debug APK on the device `adb devices` reports. Push then
# `pm install` rather than `adb install`: the Honor (BMH-AN10) asks for an
# on-device confirmation, and the streaming form waited without returning.
install: build
    scripts/android-alert.sh
    adb push android/app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/blustroke.apk
    adb shell pm install -r /data/local/tmp/blustroke.apk
    adb shell rm -f /data/local/tmp/blustroke.apk

# Install the Moonshine probe APK. `build` assembles both application modules,
# so the APK is already there; push then `pm install` for the same
# on-device-confirmation reason `install` does.
install-moonshine: build
    scripts/android-alert.sh
    adb push android/moonshine/build/outputs/apk/debug/moonshine-debug.apk /data/local/tmp/blustroke-moonshine.apk
    adb shell pm install -r /data/local/tmp/blustroke-moonshine.apk
    adb shell rm -f /data/local/tmp/blustroke-moonshine.apk

# Render the app headless: build the debug APK, boot a project-local x86_64
# AVD, walk the three destinations into var/screens/<destination>.png, then
# capture the brand bar's model line: model-tip.png, and model-tip-x2.png after
# seeding a two-pass pair (ellipsized line, x2 badge, both names in the tip).
# Needs /dev/kvm; the first run creates the AVD under the gitignored var/,
# cold-boots and saves a snapshot, and later runs load it in seconds. Set
# BLUSTROKE_SCREENS_COLD=1 to force the cold boot (and rebuild the snapshot).
# Outside `just check` — the PNGs are review evidence, not a gate.
screens: build
    scripts/android-screens.sh

# Follow the app's logcat tags (link, service, probe). Ctrl-C to stop. Use this
# when the app says "no dongle": the scan lines show whether the phone's radio
# sees anything at all, before blaming the dongle.
logs:
    adb logcat -v time -s BlustrokeProbe BlustrokeLink BlustrokeService BlustrokeDictation

# Show the devices adb sees and whether each is authorized.
devices:
    adb devices -l

# --- pinned assets -----------------------------------------------------------
# Every model payload is pinned by URL and sha256. `sherpa` and `models` are
# idempotent: a file already on disk with the recorded hash is left alone, so a
# re-run touches the network only for what is missing or corrupt, and a
# substituted artifact fails the hash check instead of shipping silently. The
# WAV fixtures are generated, never committed.

# sherpa-onnx v1.13.8 Android release. The tarball carries the arm64-v8a .so
# files; the Kotlin API is a separate checkout at the same tag (there is no
# Maven artifact and no AAR in the release).
sherpa_android_url := "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-v1.13.8-android.tar.bz2"
sherpa_android_sha256 := "2ff63469a71cb6009aa2e3ed5f4a670f8abdcbe4bb9ffd23776afc792a6b4f44"
sherpa_tag := "v1.13.8"
sherpa_repo := "https://github.com/k2-fsa/sherpa-onnx.git"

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

# Fetch and vendor the sherpa-onnx Android native libraries and Kotlin API.
# The .so files land in the gitignored app jniLibs; the Kotlin API sources are
# vendored under android/app/src/main/java/com/k2fsa/sherpa/onnx/ and compiled
# by AGP 9.4's built-in Kotlin (no separate AAR build — its Gradle module pins
# an older AGP and the Kotlin Gradle plugin we deliberately do not carry).
sherpa:
    scripts/android-sherpa.sh "{{ sherpa_android_url }}" "{{ sherpa_android_sha256 }}" "{{ sherpa_tag }}" "{{ sherpa_repo }}"

# Print the selected catalog models as `id role name sha256 url` lines.
# MODEL is a model id, `all`, or the default `default` (the entry the app falls
# back to). A helper for the model recipes, not a user-facing command.
catalog-files MODEL='default':
    scripts/android-catalog-files.sh "{{ MODEL }}" "{{ model_catalog }}"

# Regenerate the committed hotword vocab assets from the bpe.model each catalog
# entry pins. The engine's encoder reads the vocab text, not the binary model,
# so the export is committed under assets/hotwords/; this recipe fetches the
# pinned models (network, like `references`) and re-exports with sherpa's own
# script, so a new model or a sentencepiece bump lands as a reviewable diff.
# Not a check arm: the assets are committed and the export needs network.
hotwords-vocab: sherpa
    scripts/android-hotwords-vocab.sh "{{ model_catalog }}"

# Fetch the pinned streaming zipformer int8 default into the gitignored
# android/models/; the device-push recipes take the WAV fixtures from
# `samples`. Nothing is bundled in the APK. Fetch a non-default entry with
# `just android model <id>`; MODEL=all fetches every entry (the fp32 encoder
# is ~262 MB on its own).
models:
    scripts/android-models.sh "{{ models_root }}" default

# Fetch one named catalog entry (or `all`) into the gitignored android/models/.
# Separate from `models` so the default install stays small.
model MODEL:
    scripts/android-models.sh "{{ models_root }}" "{{ MODEL }}"

# Generate the 16 kHz mono WAV probe fixtures, one per wave-1 language, with
# the scripts/say.sh TTS generator. $TTS_URL points at an OpenAI-compatible
# /v1/audio/speech endpoint (default http://localhost:8086); $TTS_MODEL and
# $TTS_VOICE override the model and voice, and the script picks a per-language
# voice for the default model. Existing fixtures are kept, so a re-run is
# offline once they are on disk. This is the one recipe here that needs a
# server, so it is a dependency of `just android probe`, not of the model
# fetches.
samples:
    nix shell nixpkgs#sox nixpkgs#jq nixpkgs#curl -c scripts/say.sh all

# Moonshine Voice tiny streaming English (34M params), the quantized ONNX
# Runtime (.ort) set the 0.1.5 AAR's native catalog names. Nine files, ~74 MiB
# total; the attention decoder is the optional word-timestamp head. Fetched into
# the gitignored android/models/ and pushed to the Moonshine probe app's
# external files dir, never bundled.
moonshine_base := "https://download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21"
moonshine_dir := "android/models/moonshine-tiny-streaming-en"

moonshine-models:
    scripts/android-moonshine-models.sh "{{ moonshine_base }}" "{{ moonshine_dir }}"

# Push every fetched catalog model, one directory per id, and the generated
# WAV fixtures to the app's external files dir. The app loads models from
# getExternalFilesDir(null)/models/<id> and picks `sample-<tag>.wav` for the
# active profile's language, so every fixture is pushed under its own name.
push-models: models
    scripts/android-push-models.sh "{{ models_root }}"

# Push the Moonshine model and sample WAV to the moonshine app's external files
# dir. Same contract as `push-models`, different applicationId; the Moonshine
# probe app knows only the English `sample.wav`.
push-moonshine-models: moonshine-models models
    scripts/android-push-moonshine-models.sh "{{ moonshine_dir }}"

# One-shot: fetch assets, synthesize the WAV fixtures, build and install the
# APK, push the models and fixtures. Needs a TTS server (see `samples`).
probe: sherpa samples models install push-models

# One-shot for the Moonshine probe: fetch model, install, push assets.
moonshine-probe: samples moonshine-models install-moonshine push-moonshine-models
