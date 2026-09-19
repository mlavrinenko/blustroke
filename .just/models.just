# The pinned STT payloads: sherpa-onnx native libraries, the catalog models,
# the Moonshine set and the WAV fixtures. Every download is pinned by URL and
# sha256, and `android-sherpa` / `android-models` are idempotent: a file
# already on disk with the recorded hash is left alone, so a re-run touches
# the network only for what is missing or corrupt, and a substituted artifact
# fails the hash check instead of shipping silently. The WAV fixtures are
# generated, never committed.

set shell := ["bash", "-eo", "pipefail", "-c"]
set quiet := true
set ignore-comments := true
set working-directory := '..'

# Fetch a pinned artifact to DEST unless its sha256 already matches. A SHA of
# `unpinned` downloads once and prints the hash to record: for a vendor that
# blocks this host (Nordic answers Cloudflare 1009), so the wiring is in place
# and the first fetch from an allowed network pins it. Shared by the asset
# recipes below and by `references`; not a user-facing command.
fetch URL DEST SHA:
    scripts/fetch.sh "{{ URL }}" "{{ DEST }}" "{{ SHA }}"

# --- sherpa-onnx and the catalog ---------------------------------------------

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
# `just android-model <id>`; MODEL=all fetches every entry (the fp32 encoder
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
# server, so it is a dependency of `android-probe`, not of the model fetches.
samples:
    nix shell nixpkgs#sox nixpkgs#jq nixpkgs#curl -c scripts/say.sh all

# --- Moonshine probe ---------------------------------------------------------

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
