# Build, lint and install the Android app, and fetch the pinned STT payloads
# it runs on. The default shell carries JDK 17, Gradle 9.7.1 and the SDK.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Every recipe that talks to a device goes through the resolver, so a phone and
# an emulator attached at once is a clear error rather than a wrong target.
adb := "scripts/android-device.sh adb"

# Quoted because ktlint expands the globs itself; a bare `**` would be a single
# `*` to the shell. The vendored sherpa API under `com/k2fsa` is disabled in
# `.editorconfig`.
kotlin_sources := '"android/app/src/main/java/com/blustroke/app/**/*.kt" "android/app/src/test/java/com/blustroke/app/**/*.kt" "android/proto/src/**/*.kt" "android/moonshine/src/**/*.kt" "android/build.gradle.kts" "android/settings.gradle.kts" "android/app/build.gradle.kts" "android/moonshine/build.gradle.kts" "android/proto/build.gradle.kts"'

# detekt takes one comma-separated --input and does not need the Gradle scripts.
detekt_sources := "android/app/src/main/java/com/blustroke/app,android/app/src/test/java/com/blustroke/app,android/proto/src,android/moonshine/src"

# --- build, lint and install -------------------------------------------------

[doc("Assemble the debug APK.")]
build:
    scripts/gradle.sh assembleDebug

[doc("Assemble the unsigned release APK.")]
release:
    scripts/gradle.sh :app:assembleRelease

# `:proto` reads the same `proto/testdata/vectors.txt` as the Rust suite, so the
# two codecs cannot drift.
[doc("Run the Kotlin proto codec's and app's JVM tests.")]
test:
    scripts/gradle.sh :proto:test :app:testDebugUnitTest

# The modules set `allWarningsAsErrors`, so a warning fails here.
[doc("Compile every Kotlin source set.")]
compile:
    scripts/gradle.sh :proto:compileTestKotlin :app:compileDebugUnitTestKotlin :moonshine:compileDebugKotlin

[doc("Check the Kotlin tree with ktlint and detekt.")]
lint:
    ktlint {{ kotlin_sources }}
    detekt --build-upon-default-config --config detekt.yml --parallel --jvm-target 17 --input {{ detekt_sources }}

[doc("Fix everything `lint` reports; idempotent, so safe in `fix-check`.")]
fmt:
    ktlint -F {{ kotlin_sources }}

[doc("Run the Android gate for app work: the lint plus the compile.")]
check: lint compile

# --- user-visible text -------------------------------------------------------

[doc("Write every user-visible string to var/labels.md for review.")]
labels:
    scripts/android-labels.py

# Vale reads the English through its HTML reader, which keeps the file's line
# numbers and drops the comments; the Markdown reader would read the four-space
# indent as a code block and skip the rest of the file.
[doc("Check the app's user-visible text with Vale and the level gate.")]
labels-check:
    vale --no-global --config=.config/vale-ui.ini --output=line android/app/src/main/res/values/strings.xml
    scripts/check-vale-levels.sh

[doc("Wake the phone, buzz it twice and post a heads-up so a human approves the install.")]
alert:
    scripts/android-alert.sh

# Push then `pm install` rather than `adb install`: the Honor asks for an
# on-device confirmation, and the streaming form waited without returning.
[doc("Install the debug APK on the device `adb devices` reports.")]
install: build
    scripts/android-alert.sh
    {{ adb }} push android/app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/blustroke.apk
    {{ adb }} shell pm install -r /data/local/tmp/blustroke.apk
    {{ adb }} shell rm -f /data/local/tmp/blustroke.apk

[doc("Install the Moonshine probe APK.")]
install-moonshine: build
    scripts/android-alert.sh
    {{ adb }} push android/moonshine/build/outputs/apk/debug/moonshine-debug.apk /data/local/tmp/blustroke-moonshine.apk
    {{ adb }} shell pm install -r /data/local/tmp/blustroke-moonshine.apk
    {{ adb }} shell rm -f /data/local/tmp/blustroke-moonshine.apk

# Needs /dev/kvm; the first run creates the AVD under var/, cold-boots and saves
# a snapshot, and later runs load it in seconds. BLUSTROKE_SCREENS_COLD=1 forces
# the cold boot.
[doc("Render the app headless into review screenshots under var/screens/.")]
screens: build
    scripts/android-screens.sh

[doc("Refresh the screenshots the README shows, under docs/screens/.")]
screens-readme: models screens
    scripts/android-screens-readme.sh

# The AVD lives in the shared state root, so `just land` cannot take it with a
# worktree. Idempotent: an existing AVD is left alone.
[doc("Create the shared x86_64 AVD and print its boot command.")]
avd:
    scripts/android-avd.sh

[doc("Follow the app's logcat tags (link, service, probe).")]
logs:
    {{ adb }} logcat -v time -s BlustrokeProbe BlustrokeLink BlustrokeService BlustrokeDictation

[doc("Show the devices adb sees and whether each is authorized.")]
devices:
    {{ adb }} devices -l

# --- pinned assets -----------------------------------------------------------

# sherpa-onnx v2.0.3 Android release. The tarball carries both ABIs' .so
# files; the Kotlin API is a separate checkout at the same tag (there is no
# Maven artifact and no AAR in the release).
sherpa_android_url := "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-v2.0.3-android.tar.bz2"
sherpa_android_sha256 := "2a30b222abae6d5cf544df4a1c27944279449c25dbb9c755097189cb45db1df0"
sherpa_tag := "v2.0.3"
sherpa_repo := "https://github.com/k2-fsa/sherpa-onnx.git"

# Android NDK r27d (clang 18, the same line the shipped onnxruntime was built
# with) for the separator JNI shim.
separator_ndk_url := "https://dl.google.com/android/repository/android-ndk-r27d-linux.zip"
separator_ndk_sha256 := "601246087a682d1944e1e16dd85bc6e49560fe8b6d61255be2829178c8ed15d9"

# The tracked asset the app also reads, so this recipe and the in-app download
# cannot drift. Format: `[model <id>]` sections with `key value` metadata and
# `file <role> <name> <sha256> <url>` lines.
model_catalog := "android/app/src/main/assets/model-catalog.txt"
models_root := "android/models/sherpa"

[doc("Fetch and vendor the sherpa-onnx Android native libraries and Kotlin API.")]
sherpa:
    scripts/android-sherpa.sh "{{ sherpa_android_url }}" "{{ sherpa_android_sha256 }}" "{{ sherpa_tag }}" "{{ sherpa_repo }}"

[doc("Build the separator JNI shim with the pinned NDK against the app's own onnxruntime.")]
separator-native: sherpa
    scripts/android-separator-native.sh "{{ separator_ndk_url }}" "{{ separator_ndk_sha256 }}"

[doc("Prepare the APK's native libraries and notices for both Android ABIs.")]
native: separator-native
    scripts/android-tinyasr.sh

[doc("Replay synthetic WAVs with TinyASR from a local checkout (Linux host).")]
tinyasr-eval SOURCE *ARGS:
    python3 scripts/tinyasr-eval.py "{{ SOURCE }}" {{ ARGS }}

[doc("Generate the technical English and mixed Russian WAVs with the configured TTS server.")]
technical-samples:
    nix shell nixpkgs#sox nixpkgs#jq nixpkgs#curl -c scripts/say.sh technical

[doc("Compare TinyASR with Zipformer and T-one on a disposable AVD.")]
tinyasr-probe: build avd technical-samples (model "tinyasr-en-ru-uk") (model "zipformer-en-int8") (model "t-one-ru")
    scripts/android-tinyasr-probe.sh

# MODEL is a model id, a diarization bundle id, `all`, or the default `default`.
[doc("Print the selected catalog entries as `id role name sha256 url` lines.")]
catalog-files MODEL='default':
    scripts/android-catalog-files.sh "{{ MODEL }}" "{{ model_catalog }}"

# The engine's encoder reads the vocab text, not the binary model, so the export
# is committed under assets/hotwords/. Needs network, like `references`.
[doc("Regenerate committed hotword vocab assets from each catalog entry's bpe.model.")]
hotwords-vocab: sherpa
    scripts/android-hotwords-vocab.sh "{{ model_catalog }}"

[doc("Fetch the pinned default streaming zipformer int8 model into android/models/.")]
models:
    scripts/android-models.sh "{{ models_root }}" default

[doc("Fetch one named catalog entry (or `all`) into the gitignored android/models/.")]
model MODEL:
    scripts/android-models.sh "{{ models_root }}" "{{ MODEL }}"

# $TTS_URL points at an OpenAI-compatible /v1/audio/speech endpoint (default
# http://localhost:8086); $TTS_MODEL and $TTS_VOICE override the model and voice.
# Existing fixtures are kept, so a re-run is offline once they are on disk.
[doc("Generate the 16 kHz mono WAV probe fixtures with the scripts/say.sh TTS generator.")]
samples:
    nix shell nixpkgs#sox nixpkgs#jq nixpkgs#curl -c scripts/say.sh all

# Moonshine Voice tiny streaming English (34M params), the quantized ONNX
# Runtime (.ort) set the 0.1.5 AAR's native catalog names. Nine files, ~74 MiB.
moonshine_base := "https://download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21"
moonshine_dir := "android/models/moonshine-tiny-streaming-en"

[doc("Fetch the pinned Moonshine tiny streaming English model.")]
moonshine-models:
    scripts/android-moonshine-models.sh "{{ moonshine_base }}" "{{ moonshine_dir }}"

# The app loads models from getExternalFilesDir(null)/models/<id> and picks
# `sample-<tag>.wav` for the active profile's language.
[doc("Push every fetched catalog model and WAV fixture to the app's external files dir.")]
push-models: models
    scripts/android-push-models.sh "{{ models_root }}"

# Same contract as `push-models`, different applicationId; the Moonshine probe
# app knows only the English `sample.wav`.
[doc("Push the Moonshine model and sample WAV to the moonshine app's external files dir.")]
push-moonshine-models: moonshine-models models
    scripts/android-push-moonshine-models.sh "{{ moonshine_dir }}"

[doc("Fetch, build, install and push everything the app needs, in one command.")]
probe: sherpa samples models install push-models

# The diarization bundle is opt-in, so `probe` does not fetch it: `just android
# model <bundle-id>` first, then this. The device is measured over the synthetic
# four-voice fixture (en/ru/zh/es); DIARIZE_FIXTURE scores another fixture.
[doc("Measure the diarization bundle on the attached phone headlessly.")]
diarize-probe *ARGS:
    scripts/android-diarization-probe.sh {{ ARGS }}

# The separator is opt-in too: `just android model sepformer-wsj02mix-int8` and
# `push-models` first, plus `just android samples` for the overlap fixture.
[doc("Measure the overlapped-speech separator on the attached phone headlessly.")]
separator-probe *ARGS:
    scripts/android-separator-probe.sh {{ ARGS }}

# Synthesize a two-voice fixture and score the live diarization colours; needs
# the TTS server and a debuggable build.
[doc("Measure the live diarization pass on the attached phone headlessly.")]
live-probe *ARGS:
    scripts/android-live-probe.sh {{ ARGS }}

# MINUTES picks the pass form: a short session fits the one-pass RAM gate, a long
# one runs in windows. Drives Sessions -> open -> Listen -> Re-diarize.
[doc("Measure the whole-session re-diarization on the attached phone headlessly.")]
rediarize-probe *ARGS:
    scripts/android-rediarize-probe.sh {{ ARGS }}

# Recording drives a real Listen session, so it needs the app installed and the
# fixture pushed. It waits for the service's "mic capture started" line.
[doc("Record one live Listen session from a host-played fixture, then list the store.")]
record-session *ARGS:
    scripts/android-record-session.sh {{ ARGS }}

[doc("List the sessions recorded in the app's private storage.")]
sessions:
    scripts/android-sessions.sh

[doc("Fetch the model, install and push assets for the Moonshine probe in one command.")]
moonshine-probe: samples moonshine-models install-moonshine push-moonshine-models
