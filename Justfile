set quiet := true

# Shell for every non-shebang recipe line. `-e` aborts the line at its first
# failing command, `-o pipefail` makes a failure anywhere in a pipeline count
# (neither holds in just's default `sh -cu`), so recipes need no per-recipe
# `set -eo pipefail` preamble. No `-u`: recipe bodies interpolate `{{ }}`
# values and read optional env overrides, where an unset name should expand
# empty, not abort. Note that just runs each recipe LINE in a fresh shell —
# a recipe needing one shell across several lines (a variable read back
# later, a `trap`) still carries its own `#!/usr/bin/env bash` shebang, and
# `set shell` does not apply to those.
set shell := ["bash", "-eo", "pipefail", "-c"]

# Keep `#` lines inside a plain recipe in the justfile instead of handing each
# one to its own throwaway shell. Shebang recipe bodies are untouched.
set ignore-comments := true

# List available recipes
default:
    @just --list

# Type via paired device
type something="hi from blustroke" pause="3":
    sleep {{ pause }}
    cargo run -- type "{{ something }}"

# Type a sequence of snapshots in one session, one Reset then each text in
# order. Use for the append/replace/delete desk test, e.g.
# `just revise "hi" "hi again" "hel"`. The `type` recipe takes one text, so
# this is a separate recipe rather than a retarget of it. `$@` (via
# positional-arguments) forwards each text as one argv entry: interpolating
# the variadic directly would split a text containing spaces.
[positional-arguments]
revise +snapshots:
    sleep 3
    cargo run -- type "$@"

# Pair a fresh dongle. Bonding is only possible while SW1 is held, so the
# script connects first, waits for the button, then asks BlueZ to pair.
# btleplug has no Linux pairing API, so the CLI cannot do this itself.
pair mac="":
    #!/usr/bin/env bash
    set -euo pipefail
    if [ -z "{{ mac }}" ]; then
        mac=$(bluetoothctl --timeout 10 scan on 2>/dev/null \
            | sed 's/\x1b\[[0-9;]*m//g' \
            | grep -oE '([0-9A-F]{2}:){5}[0-9A-F]{2} blustroke' \
            | head -1 | cut -d' ' -f1)
    fi
    [ -n "$mac" ] || { echo "no blustroke dongle found advertising" >&2; exit 1; }
    echo "dongle: $mac"
    bluetoothctl connect "$mac" || true
    read -rp "Hold SW1 until the window LED lights, then press Enter... " _
    bluetoothctl pair "$mac"
    bluetoothctl info "$mac" | grep -E 'Paired|Bonded' || true
    bluetoothctl disconnect "$mac" || true

# Type snapshots, then cut the BLE link mid-typing to exercise the firmware's
# release-all. Focus the editor during the pause; the cut happens `CUT_DELAY`
# seconds after the link comes up, so `CUT_PAUSE=3 CUT_DELAY=1 just cut "…"`.
# A long snapshot gives the cut more typing to land in, e.g. a couple of
# sentences. The CLI's error on the dropped link is expected; check the editor
# for a repeating character or a stuck modifier afterwards.
[positional-arguments]
cut +snapshots:
    #!/usr/bin/env bash
    set -uo pipefail
    pause=${CUT_PAUSE:-3}
    delay=${CUT_DELAY:-0.5}
    mac=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
    [ -n "$mac" ] || { echo "no blustroke device known to bluetoothd" >&2; exit 1; }
    echo "dongle: $mac, cut ${delay}s after the link comes up"
    sleep "$pause"
    cargo run -q -- type "$@" &
    cli=$!
    connected=no
    for _ in $(seq 1 50); do
        if bluetoothctl info "$mac" 2>/dev/null | grep -q 'Connected: yes'; then
            connected=yes
            break
        fi
        kill -0 "$cli" 2>/dev/null || break
        sleep 0.2
    done
    [ "$connected" = yes ] || echo "warning: never saw the link come up" >&2
    sleep "$delay"
    bluetoothctl disconnect "$mac" || true
    wait "$cli" || true
    echo "link $mac cut; check the editor for a stuck key"

# clippy-fix before fmt: a clippy autofix can land unformatted, so format after
# it, and the `check` that follows (which re-runs fmt-check) stays green.
# Run fixes, then other checks
fix-check: eject clippy-fix fmt fmt-kotlin check

# Run all checks in parallel (fmt + clippy + tests + unused deps + Kotlin lint
# + Kotlin compile + file size + drift + copy-paste + privacy + secrets, each
# also for the separate firmware workspace). Each arm is `just mmz <subgate>` —
# mmz wraps it, so a no-op `just check` re-run skips every arm whose declared
# inputs are unchanged, and `mmz --is-fresh --tag gate` asserts they all passed
# without running any. Per-rule scopes and the `gate` tag live in
# .mmz/config.yaml. The shell is one default shell, so every arm starts there.
[parallel]
check: (mmz "fmt-check") (mmz "clippy") (mmz "test") (mmz "machete") \
       (mmz "lint-kotlin") (mmz "android-compile") (mmz "check-file-size") \
       (mmz "check-dry") (mmz "privacy-check") (mmz "secrets-check") \
       (mmz "outdatty-check") (mmz "layouts-check") (mmz "firmware-fmt") \
       (mmz "firmware-clippy") (mmz "firmware-machete")

# Wrap a just recipe in mmz: `just mmz fmt-check` runs `mmz just fmt-check`. The
# double hop makes mmz the cache identity (rule name `just <recipe>` in
# .mmz/config.yaml), uniform across every sub-gate of `just check`. `just test
# <filter>` (a developer query, no `mmz`) bypasses this recipe and stays plain
# `cargo nextest` with ARGS — and the `just test` rule is `match: exact`, so
# even a stray `just mmz test <filter>` cannot record the full-suite identity
# off a filtered subset.
#
# `[no-exit-message]`: on a miss mmz prints its own reason, and just's
# `error: Recipe 'mmz' failed` line above the real output only buries it.
[no-exit-message]
mmz *ARGS:
    mmz just {{ ARGS }}

# Show each memoized rule's freshness — i.e. which arms of `just check` would
# actually re-run, and whether the pre-commit hook's `mmz --is-fresh --tag
# gate` would pass right now. Reads mmz's records; runs no gate.
status:
    mmz --status

# Fail if a source changed without its dependents being re-confirmed
outdatty-check:
    outdatty check

# Re-confirm dependency groups: record current hashes into outdatty.lock
outdatty-update:
    outdatty update

# Regenerate the app's layout asset from pinned xkb data. Adding a layout is a
# row in scripts/layouts.tsv, never a Kotlin or Rust table.
layouts:
    python3 scripts/generate-layouts.py

# Fail when the committed asset no longer matches the generator's output, so a
# hand-edit or a stale asset cannot ride a cached pass.
layouts-check:
    python3 scripts/generate-layouts.py --check

# Run tests only. nextest is the gate: one process per test, so a panic or a
# hang is isolated, and `status-level = "fail"` makes a green run print its
# summary while a failure still prints in full. The flag below is redundant
# beside `.config/nextest.toml` and kept deliberately: `cargo llvm-cov nextest`
# (just cover) ACCEPTS and IGNORES `--status-level`, so the profile file is the
# only place both runners read it, and the flag keeps this bare command
# self-describing.
#
# Deliberately no doctest pass: the tree carries none. A crate that grows one
# adds its `cargo test --doc` pass then, so nothing stops being tested unseen.
[positional-arguments]
test *ARGS:
    cargo nextest run --workspace --status-level fail "$@"

# Run clippy only
clippy:
    cargo clippy --workspace --all-targets -q -- -D warnings

# Auto-fix clippy warnings (allow-dirty/-staged: fix-check runs pre-commit, tree is dirty).
clippy-fix:
    cargo clippy --fix --workspace --all-targets --allow-dirty --allow-staged -- -D warnings
    cd firmware && cargo clippy --fix --allow-dirty --allow-staged -- -D warnings

# Build the project
build *args:
    cargo build --workspace -q {{ args }}

# Build the dongle firmware. The `cd` matters: cargo reads `.cargo/config.toml`
# from the working directory, so `cargo build --manifest-path firmware/...` from
# the repo root silently drops the target and the `-Tlink.x` link argument,
# producing a mis-linked ELF.
firmware *ARGS:
    cd firmware && cargo build {{ ARGS }}

# Build the image `just flash` writes. The unoptimized debug image nearly
# fills the app region, so the shipped image is the release one.
firmware-release *ARGS:
    cd firmware && cargo build --release {{ ARGS }}

# Flash an ELF onto the nRF52840 Dongle over the Open Bootloader. The dongle
# must already be in DFU mode (USB 1915:521f): press RESET and replug while the
# button is held. Reading the CDC-ACM port needs the udev uaccess rule from
# ~/.nix; nrfdfu exits with a plain "no matching USB serial device found"
# message when no DFU device is attached, so no guard is needed here.
# Builds the release image first; pass ELF=... to flash a different one.
flash ELF='firmware/target/thumbv7em-none-eabi/release/firmware': firmware-release
    nrfdfu {{ ELF }}

# --- Android STT probe assets ------------------------------------------------
# Every model payload is pinned by URL and sha256. `android-sherpa` and
# `android-models` are idempotent: a file already on disk with the recorded hash
# is left alone, so a re-run touches the network only for what is missing or
# corrupt, and a substituted artifact fails the hash check instead of shipping
# silently. The WAV fixtures are generated, never committed.

# sherpa-onnx v1.13.8 Android release. The tarball carries the arm64-v8a .so
# files; the Kotlin API is a separate checkout at the same tag (there is no
# Maven artifact and no AAR in the release).
sherpa_android_url := "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-v1.13.8-android.tar.bz2"
sherpa_android_sha256 := "2ff63469a71cb6009aa2e3ed5f4a670f8abdcbe4bb9ffd23776afc792a6b4f44"
sherpa_tag := "v1.13.8"
sherpa_repo := "https://github.com/k2-fsa/sherpa-onnx.git"

# Streaming zipformer English 2023-06-26 transducers: the int8 default and the
# fp32 encoder variant. The file names, URLs and sha256 pins live in the tracked
# asset the app also reads
# (android/app/src/main/assets/model-catalog.txt), so this recipe and the
# in-app download cannot drift. The format is `[model <id>]` sections with
# `key value` metadata and `file <role> <name> <sha256> <url>` lines; the
# parser lives in `android-catalog-files` below. `fetch` still does the
# idempotent pinned fetch.
model_catalog := "android/app/src/main/assets/model-catalog.txt"
models_root := "android/models/sherpa"

# Print the selected catalog models as `id role name sha256 url` lines.
# MODEL is a model id, `all`, or the default `default` (the entry the app falls
# back to). A helper for the model recipes, not a user-facing command.
android-catalog-files MODEL='default':
    #!/usr/bin/env bash
    set -euo pipefail
    awk -v want='{{ MODEL }}' '
        /^[[:space:]]*#/ { next }
        /^[[:space:]]*$/ { next }
        /^\[model / { id = $2; sub(/\]$/, "", id); next }
        $1 == "default" && $2 == "true" { def = id; next }
        $1 == "file" {
            n[id]++
            role[id, n[id]] = $2
            name[id, n[id]] = $3
            sha[id, n[id]] = $4
            url[id, n[id]] = $5
            present[id] = 1
        }
        END {
            for (id in present) {
                if (want == "default" && id != def) continue
                if (want != "default" && want != "all" && want != id) continue
                for (i = 1; i <= n[id]; i++) {
                    print id, role[id, i], name[id, i], sha[id, i], url[id, i]
                }
            }
        }
    ' '{{ model_catalog }}'

# Fetch a pinned artifact to DEST unless its sha256 already matches. A SHA of
# `unpinned` downloads once and prints the hash to record: for a vendor that
# blocks this host (Nordic answers Cloudflare 1009), so the wiring is in place
# and the first fetch from an allowed network pins it. Shared by the asset
# recipes below and by `references`; not a user-facing command.
fetch URL DEST SHA:
    #!/usr/bin/env bash
    set -euo pipefail
    trap 'rm -f "{{ DEST }}.part"' EXIT
    if [ "{{ SHA }}" = "unpinned" ]; then
        if [ -f "{{ DEST }}" ]; then
            exit 0
        fi
    elif [ -f "{{ DEST }}" ] && printf '%s  %s\n' "{{ SHA }}" "{{ DEST }}" | sha256sum -c --status -; then
        exit 0
    fi
    mkdir -p "$(dirname "{{ DEST }}")"
    echo "fetching {{ URL }}" >&2
    curl -fLsS --retry 3 -o "{{ DEST }}.part" "{{ URL }}"
    if [ "{{ SHA }}" = "unpinned" ]; then
        echo "unpinned: sha256=$(sha256sum "{{ DEST }}.part" | cut -d' ' -f1)  {{ DEST }}" >&2
        echo "  record it in the references recipe in the Justfile" >&2
    else
        printf '%s  %s\n' "{{ SHA }}" "{{ DEST }}.part" | sha256sum -c --quiet - >&2
    fi
    mv "{{ DEST }}.part" "{{ DEST }}"

# Fetch and vendor the sherpa-onnx Android native libraries and Kotlin API.
# The .so files land in the gitignored app jniLibs; the Kotlin API sources are
# vendored under android/app/src/main/java/com/k2fsa/sherpa/onnx/ and compiled
# by AGP 9.4's built-in Kotlin (no separate AAR build — its Gradle module pins
# an older AGP and the Kotlin Gradle plugin we deliberately do not carry).
android-sherpa:
    #!/usr/bin/env bash
    set -euo pipefail
    cache="android/.cache"
    tarball="$cache/sherpa-onnx-v1.13.8-android.tar.bz2"
    just fetch "{{ sherpa_android_url }}" "$tarball" "{{ sherpa_android_sha256 }}"
    tmp="$(mktemp -d)"
    trap 'rm -rf "$tmp"' EXIT
    tar -xjf "$tarball" -C "$tmp" \
        ./jniLibs/arm64-v8a/libsherpa-onnx-jni.so \
        ./jniLibs/arm64-v8a/libsherpa-onnx-c-api.so \
        ./jniLibs/arm64-v8a/libsherpa-onnx-cxx-api.so \
        ./jniLibs/arm64-v8a/libonnxruntime.so
    jni="android/app/src/main/jniLibs/arm64-v8a"
    mkdir -p "$jni"
    cp -f "$tmp"/jniLibs/arm64-v8a/*.so "$jni"/
    src="$cache/sherpa-onnx"
    if [ ! -d "$src/.git" ]; then
        git -c advice.detachedHead=false clone --quiet --depth 1 --branch "{{ sherpa_tag }}" "{{ sherpa_repo }}" "$src"
    fi
    if ! git -C "$src" rev-parse -q --verify "refs/tags/{{ sherpa_tag }}" >/dev/null; then
        git -C "$src" fetch --depth 1 origin tag "{{ sherpa_tag }}"
    fi
    git -c advice.detachedHead=false -C "$src" checkout -q "{{ sherpa_tag }}"
    kapi="android/app/src/main/java/com/k2fsa/sherpa/onnx"
    mkdir -p "$kapi" android/third_party/sherpa-onnx
    cp -f "$src/sherpa-onnx/kotlin-api/"*.kt "$kapi"/
    cp -f "$src/LICENSE" android/third_party/sherpa-onnx/LICENSE
    echo "sherpa-onnx {{ sherpa_tag }}: $(ls "$jni"/*.so | wc -l) libs, $(ls "$kapi"/*.kt | wc -l) Kotlin files"

# Regenerate the committed hotword vocab assets from the bpe.model each catalog
# entry pins. The engine's encoder reads the vocab text, not the binary model,
# so the export is committed under assets/hotwords/; this recipe fetches the
# pinned models (network, like `references`) and re-exports with sherpa's own
# script, so a new model or a sentencepiece bump lands as a reviewable diff.
# Not a check arm: the assets are committed and the export needs network.
android-hotwords-vocab: android-sherpa
    #!/usr/bin/env bash
    set -euo pipefail
    cache="android/.cache/hotwords"
    assets="android/app/src/main/assets/hotwords"
    mkdir -p "$cache" "$assets"
    while read -r id unit asset sha url; do
        model="$cache/$id.bpe.model"
        just fetch "$url" "$model" "$sha"
        python3 android/.cache/sherpa-onnx/scripts/export_bpe_vocab.py --bpe-model "$model"
        cp -f "${model%.model}.vocab" "$assets/$asset"
        echo "$asset ($unit, $id): $(sha256sum "$assets/$asset" | cut -d' ' -f1)"
    done < <(awk '
        /^[[:space:]]*#/ { next }
        /^[[:space:]]*$/ { next }
        /^\[model / { id = $2; sub(/\]$/, "", id); next }
        $1 == "hotwords" { print id, $2, $3, $4, $5 }
    ' '{{ model_catalog }}')
    git status --short "$assets"

# Generate the 16 kHz mono WAV probe fixtures, one per wave-1 language, with
# the scripts/say.sh TTS generator. $TTS_URL points at an OpenAI-compatible
# /v1/audio/speech endpoint (default http://localhost:8086); $TTS_MODEL and
# $TTS_VOICE override the model and voice, and the script picks a per-language
# voice for the default model. Existing fixtures are kept, so a re-run is
# offline once they are on disk. This is the one recipe here that needs a
# server, so it is a dependency of `android-probe`, not of the model fetches.
android-samples:
    nix shell nixpkgs#sox nixpkgs#jq nixpkgs#curl -c scripts/say.sh all

# Fetch the pinned streaming zipformer int8 default into the gitignored
# android/models/; the device-push recipes take the WAV fixtures from
# `android-samples`. Nothing is bundled in the APK. Fetch a non-default entry
# with `just android-model <id>`; MODEL=all fetches every entry (the fp32
# encoder is ~262 MB on its own).
android-models:
    #!/usr/bin/env bash
    set -euo pipefail
    while read -r id role name sha url; do
        just fetch "$url" "{{ models_root }}/$id/$name" "$sha"
    done < <(just android-catalog-files default)
    find {{ models_root }} -type f | sort

# Fetch one named catalog entry (or `all`) into the gitignored android/models/.
# Separate from `android-models` so the default install stays small.
android-model MODEL:
    #!/usr/bin/env bash
    set -euo pipefail
    while read -r id role name sha url; do
        just fetch "$url" "{{ models_root }}/$id/$name" "$sha"
    done < <(just android-catalog-files '{{ MODEL }}')
    find {{ models_root }} -type f | sort

# Moonshine Voice tiny streaming English (34M params), the quantized ONNX
# Runtime (.ort) set the 0.1.5 AAR's native catalog names. Nine files, ~74 MiB
# total; the attention decoder is the optional word-timestamp head. Fetched into
# the gitignored android/models/ and pushed to the Moonshine probe app's
# external files dir, never bundled.
moonshine_base := "https://download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21"
moonshine_dir := "android/models/moonshine-tiny-streaming-en"

android-moonshine-models:
    #!/usr/bin/env bash
    set -euo pipefail
    files=(
        "encoder.ort a8414e1a5dedf9f2093d7680601dd8a9b0433e7020260eafe0e370ead91134ca"
        "adapter.ort 22ecc949e146c49667fda28d102d4e30749a107dc88a396292aa8f277ef1347c"
        "cross_kv.ort 143a36667b8d05fd9d04e8c337b7ee121f37ef299aea6b3d82bdb3d3401950b4"
        "decoder_kv.ort 8852553f312adb6c9aa4d17418015049b30f412209ee569d336548c0044627de"
        "decoder_kv_with_attention.ort c1b41adca4ef75ad8dfdfc71875b5d0ae9be959865a14498da01cbddab8c02b8"
        "frontend.model.ort 5121b561417b638afce0c6c31b760e37c93cf97f80d9b0031aad1fe7b6f25d61"
        "frontend.weights.ort 217da24ac6f522ebf02da8ef288e77d1ac68d50d4a6821433182e4fbf4204bbd"
        "streaming_config.json 74fe5ddebd63b17caf59e8a3b18c17547ff7bce1642050edbb1c3962674f8950"
        "tokenizer.bin 6884b35fd6377d4c4d32336a0bc152f36b64d1e45b6503683cdc238250a8472d"
    )
    for entry in "${files[@]}"; do
        read -r name sha <<< "$entry"
        just fetch "{{ moonshine_base }}/$name" "{{ moonshine_dir }}/$name" "$sha"
    done
    ls -lh {{ moonshine_dir }}

# Push every fetched catalog model, one directory per id, and the generated
# WAV fixtures to the app's external files dir. The app loads models from
# getExternalFilesDir(null)/models/<id> and picks `sample-<tag>.wav` for the
# active profile's language, so every fixture is pushed under its own name.
android-push-models: android-models
    #!/usr/bin/env bash
    set -euo pipefail
    dest=/sdcard/Android/data/com.blustroke.app/files
    adb shell mkdir -p "$dest/models"
    shopt -s nullglob
    for dir in {{ models_root }}/*/; do
        id="$(basename "$dir")"
        adb shell mkdir -p "$dest/models/$id"
        adb push "$dir." "$dest/models/$id/"
    done
    samples=(android/models/sample*.wav)
    if [ ${#samples[@]} -gt 0 ]; then
        adb push "${samples[@]}" "$dest/"
    fi
    adb shell ls -l "$dest"

# Push the Moonshine model and sample WAV to the moonshine app's external files
# dir. Same contract as `android-push-models`, different applicationId; the
# Moonshine probe app knows only the English `sample.wav`.
android-push-moonshine-models: android-moonshine-models android-models
    #!/usr/bin/env bash
    set -euo pipefail
    dest=/sdcard/Android/data/com.blustroke.moonshine/files
    adb shell mkdir -p "$dest"
    adb push "{{ moonshine_dir }}/." "$dest/"
    if [ -f android/models/sample.wav ]; then
        adb push android/models/sample.wav "$dest/sample.wav"
    fi
    adb shell ls -l "$dest"

# One-shot: fetch assets, synthesize the WAV fixtures, build and install the
# APK, push the models and fixtures. Needs a TTS server (see android-samples).
android-probe: android-sherpa android-samples android-models android-install android-push-models

# Wake the phone, buzz it twice and post a heads-up so a human is at hand to
# approve the install that follows. Android 10 exposes no adb command that plays
# a sound (the shell notification channel has none), so the signal is tactile
# and visual; the install recipes call this first, and it is safe to run by hand.
android-alert:
    #!/usr/bin/env bash
    set -uo pipefail
    bash -c '
        adb shell input keyevent KEYCODE_WAKEUP
        adb shell cmd vibrator vibrate 400 || true
        sleep 1
        adb shell cmd vibrator vibrate 400 || true
        adb shell cmd notification post -t blustroke install "Approve the app install on the phone" || true
    '

# Install the Moonshine probe APK. `android-build` assembles both application
# modules, so the APK is already there; push then `pm install` for the same
# on-device-confirmation reason `android-install` does.
android-install-moonshine: android-build
    just android-alert
    adb push android/moonshine/build/outputs/apk/debug/moonshine-debug.apk /data/local/tmp/blustroke-moonshine.apk
    adb shell pm install -r /data/local/tmp/blustroke-moonshine.apk
    adb shell rm -f /data/local/tmp/blustroke-moonshine.apk

# One-shot for the Moonshine probe: fetch model, install, push assets.
android-moonshine-probe: android-samples android-moonshine-models android-install-moonshine android-push-moonshine-models

# Build the Android debug APK from the default shell, which carries JDK 17,
# Gradle 9.7.1 and the SDK. The wrapper fetches Gradle on first run, then AGP
# 9.4.0 builds against the SDK's build-tools 36. `cd` matters: Gradle's project
# dir is `android/` and the wrapper lives there.
android-build:
    bash -c 'cd android && ./gradlew assembleDebug'

# Run the Kotlin proto codec's and app's JVM tests. `:proto` is a plain
# `kotlin("jvm")` module — no Android plugin, no SDK, no device — and its test
# resources point at `proto/testdata/vectors.txt`, the same golden vectors the
# Rust `proto` suite reads, so the two codecs cannot drift. `:app`'s unit tests
# cover the pure BLE chunking and session logic; the test task compiles the app
# module but needs no device or emulator. The wrapper still lives under
# `android/`, and the default shell supplies JDK 17 and Gradle 9.7.1.
android-test:
    bash -c 'cd android && ./gradlew :proto:test :app:testDebugUnitTest'

# Seed the tracked device fixture (android/fixtures/devices.txt) onto an
# attached debug device, so a device check starts from a known book — Russian
# typing, two layouts, several languages — instead of manual tapping. The
# fixture is validated through DeviceBookTest first, so a malformed file
# aborts before the device is touched. Needs a debuggable `com.blustroke.app`
# (`run-as`); it writes the two profile keys into shared_prefs/blustroke.xml,
# leaves the app's other settings alone, then reads the file back and fails
# loudly when the bytes did not land. It stops when the installed build is
# older than the APK it just built, so a stale codec cannot drop the fixture.
android-device-fixtures:
    #!/usr/bin/env bash
    set -euo pipefail
    pkg=com.blustroke.app
    fixture=android/fixtures/devices.txt
    apk=android/app/build/outputs/apk/debug/app-debug.apk

    if ! adb get-state >/dev/null 2>&1; then
        echo 'android-device-fixtures: no device or emulator attached (adb get-state failed)' >&2
        exit 1
    fi

    # One Gradle call validates the fixture and builds the APK: the fixture is
    # pinned to the current codec, so the device must be running that build.
    (cd android && ./gradlew -q :app:assembleDebug :app:testDebugUnitTest --tests 'com.blustroke.app.DeviceBookTest')

    installed=$(adb shell pm path "$pkg" 2>/dev/null | sed 's/^package://' | tr -d '\r')
    if [ -z "$installed" ]; then
        echo "android-device-fixtures: $pkg is not installed; run \`just android-install\`" >&2
        exit 1
    fi
    if ! adb shell run-as "$pkg" true >/dev/null 2>&1; then
        echo "android-device-fixtures: $pkg is not debuggable (run-as failed)" >&2
        exit 1
    fi

    # A stale install silently drops records the current codec wrote — an older
    # build may not know the field count — so compare the installed APK to the
    # one just built and stop rather than seed a store the app cannot read.
    installed_mtime=$(adb shell stat -c %Y "$installed" | tr -d '\r')
    if [ "$installed_mtime" -lt "$(stat -c %Y "$apk")" ]; then
        echo "android-device-fixtures: the installed $pkg predates $apk; run \`just android-install\` so the device codec matches the fixture" >&2
        exit 1
    fi

    existing=$(mktemp)
    xml=$(mktemp)
    back=$(mktemp)
    trap 'rm -f "$existing" "$xml" "$back"' EXIT

    # Stop the app BEFORE touching the store: a live process holds it in memory
    # and would flush it back over the file.
    adb shell am force-stop "$pkg"
    adb exec-out run-as "$pkg" cat shared_prefs/blustroke.xml > "$existing" 2>/dev/null || true

    # Encode the fixture as the SharedPreferences XML Android reads, reusing the
    # existing file so the app's other settings survive. Android's writer
    # escapes `&`, `<`, `>` and every C0 control byte as a decimal reference
    # (U+001F becomes `&#31;`), so the store the codec tolerates round-trips
    # through the platform's own format.
    python3 - "$fixture" "$existing" > "$xml" <<'PY'
    import re
    import sys

    values = {}
    with open(sys.argv[1], encoding="utf-8") as handle:
        for raw in handle:
            line = raw.rstrip("\n")
            if not line or line.startswith("#"):
                continue
            key, _, value = line.partition("=")
            values[key] = value
    missing = {"active_device", "devices"} - values.keys()
    if missing:
        raise SystemExit("fixture is missing: " + ", ".join(sorted(missing)))

    def escape(value):
        out = []
        for ch in value:
            if ch == "&":
                out.append("&amp;")
            elif ch == "<":
                out.append("&lt;")
            elif ch == ">":
                out.append("&gt;")
            elif ch == '"':
                out.append("&quot;")
            elif ord(ch) < 0x20:
                out.append("&#%d;" % ord(ch))
            else:
                out.append(ch)
        return "".join(out)

    def element(key):
        return '<string name="%s">%s</string>' % (key, escape(values[key]))

    try:
        with open(sys.argv[2], encoding="utf-8") as handle:
            xml = handle.read()
    except FileNotFoundError:
        xml = ""

    if xml.strip():
        for key in ("active_device", "devices"):
            pattern = re.compile(r'<string name="%s">.*?</string>' % re.escape(key), re.S)
            if pattern.search(xml):
                xml = pattern.sub(lambda _match, e=element(key): e, xml)
            else:
                xml = xml.replace("</map>", "    " + element(key) + "\n</map>", 1)
        for key in ("active_device", "devices"):
            if element(key) not in xml:
                raise SystemExit("could not place " + key + " in the existing store")
    else:
        xml = (
            "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
            + "<map>\n"
            + "".join("    " + element(key) + "\n" for key in ("active_device", "devices"))
            + "</map>\n"
        )
    sys.stdout.write(xml)
    PY

    adb shell run-as "$pkg" mkdir -p shared_prefs
    adb shell "run-as $pkg sh -c 'cat > shared_prefs/blustroke.xml'" < "$xml"

    # Read the store back rather than trust the write: the XML is Android's
    # format, not ours, and `run-as` truncates silently if it cannot write. The
    # file compared against still carries every setting the merge preserved.
    adb exec-out run-as "$pkg" cat shared_prefs/blustroke.xml > "$back"
    if ! cmp -s "$xml" "$back"; then
        echo 'android-device-fixtures: seeded file did not read back unchanged' >&2
        diff -u "$xml" "$back" >&2 || true
        exit 1
    fi
    adb shell am force-stop "$pkg"

    active=$(sed -n 's/^active_device=//p' "$fixture")
    echo "seeded $fixture onto $pkg (active $active)"

# Every Kotlin source ktlint owns: the app's own package (the vendored sherpa
# API under `com/k2fsa` is disabled in `.editorconfig`), the `:proto` and
# `:moonshine` modules, and the Gradle scripts. Quoted because ktlint expands
# the globs itself; a bare `**` would be a single `*` to the shell.
kotlin_sources := '"android/app/src/main/java/com/blustroke/app/**/*.kt" "android/app/src/test/java/com/blustroke/app/**/*.kt" "android/proto/src/**/*.kt" "android/moonshine/src/**/*.kt" "android/build.gradle.kts" "android/settings.gradle.kts" "android/app/build.gradle.kts" "android/moonshine/build.gradle.kts" "android/proto/build.gradle.kts"'

# The same tree for detekt, which takes one comma-separated --input and does
# not need the Gradle scripts (ktlint owns those).
detekt_sources := "android/app/src/main/java/com/blustroke/app,android/app/src/test/java/com/blustroke/app,android/proto/src,android/moonshine/src"

# Check the Kotlin tree with ktlint and detekt. Both linters carry their own
# JRE and run from the default shell, like every other `just check` arm.
lint-kotlin:
    ktlint {{ kotlin_sources }}
    detekt --build-upon-default-config --config detekt.yml --parallel --jvm-target 17 --input {{ detekt_sources }}

# Fix everything `lint-kotlin` reports; idempotent, so safe in `fix-check`.
fmt-kotlin:
    ktlint -F {{ kotlin_sources }}

# Compile every Kotlin source set. The modules set `allWarningsAsErrors`, so a
# warning fails here. This is a `just check` arm; the default shell carries the
# SDK, so it runs bare.
android-compile:
    bash -c 'cd android && ./gradlew :proto:compileTestKotlin :app:compileDebugUnitTestKotlin :moonshine:compileDebugKotlin'

# The Android gate for app work: the lint plus the compile. The check job runs
# both arms; this is one command to run them by hand.
android-check: lint-kotlin android-compile

# Install the debug APK on the device `adb devices` reports. Builds first; the
# default shell carries adb, so no extra hop is needed. Push then
# `pm install` rather than `adb install`: the Honor (BMH-AN10) asks for an
# on-device confirmation, and the streaming form waited without returning.
android-install: android-build
    just android-alert
    adb push android/app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/blustroke.apk
    adb shell pm install -r /data/local/tmp/blustroke.apk
    adb shell rm -f /data/local/tmp/blustroke.apk

# Render the app headless: build the debug APK, boot a project-local x86_64
# AVD, walk the three destinations into var/screens/<destination>.png, then
# capture the brand bar's model line: model-tip.png, and model-tip-x2.png after
# seeding a two-pass pair (ellipsized line, x2 badge, both names in the tip).
# Needs /dev/kvm; the first run creates the AVD under the gitignored var/,
# cold-boots and saves a snapshot, and later runs load it in seconds. Set
# BLUSTROKE_SCREENS_COLD=1 to force the cold boot (and rebuild the snapshot).
# Outside `just check` — the PNGs are review evidence, not a gate, and a
# booting emulator has no business blocking a commit.
android-screens: android-build
    scripts/android-screens.sh

# Show the devices adb sees and whether each is authorized.
android-devices:
    adb devices -l

# Follow the app's logcat tags (link, service, probe). Ctrl-C to stop. Use this
# when the app says "no dongle": the scan lines show whether the phone's radio
# sees anything at all, before blaming the dongle.
android-logs:
    adb logcat -v time -s BlustrokeProbe BlustrokeLink BlustrokeService BlustrokeDictation

# Scan from this host and say whether the dongle advertises. Only meaningful
# while no phone is connected: a connected peripheral stops advertising, so a
# working dongle linked to the app is invisible here. A stale host bond can
# hide it too; `just dongle-forget` clears that. If nothing is connected and
# this still sees nothing, the dongle is not advertising — busy, hung or out of
# range — and it is not a phone problem.
dongle-scan:
    #!/usr/bin/env bash
    set -euo pipefail
    out=$(bluetoothctl --timeout 10 scan on 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' || true)
    if line=$(grep -i blustroke <<<"$out" | head -1) && [ -n "$line" ]; then
        echo "advertising: $line"
    else
        seen=$(grep -c 'NEW.*Device' <<<"$out" || true)
        echo "blustroke not seen in a 10s scan (devices seen: $seen)"
        echo "if a phone is linked it will not advertise; if not, try 'just dongle-forget'"
        exit 1
    fi

# Remove this host's bond to the dongle. A stale host bond can hide the dongle
# from discovery and can compete with the phone for the link, so clear it
# before debugging a "missing" dongle.
dongle-forget:
    #!/usr/bin/env bash
    set -euo pipefail
    mac=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
    if [ -z "$mac" ]; then
        echo 'no blustroke entry on this host'
        exit 0
    fi
    bluetoothctl remove "$mac"
    echo "removed $mac"

# Print the dongle's USB presence and this host's Bluetooth view of it.
dongle-state:
    #!/usr/bin/env bash
    set -euo pipefail
    lsusb | grep -i 4c4b || echo 'no blustroke USB device'
    mac=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
    if [ -n "$mac" ]; then
        bluetoothctl info "$mac" | grep -iE 'name|paired|bonded|connected' || true
    else
        echo 'no host bluetooth entry'
    fi

# Bond this host to the dongle. The dongle keeps one bond and is only bondable
# while SW1 is held, so the recipe discovers the address (or takes $DONGLE_ADDR,
# e.g. from the gitignored .env), waits for you to hold the button, then pairs.
# Pairing evicts the phone's bond: re-pair the phone afterwards.
dongle-bond:
    #!/usr/bin/env bash
    set -euo pipefail
    addr="${DONGLE_ADDR:-}"
    if [ -z "$addr" ]; then
        timeout 15 bluetoothctl --timeout 12 scan on >/dev/null 2>&1 || true
        addr=$(bluetoothctl devices 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' | awk '/blustroke/ {print $2; exit}')
    fi
    if [ -z "$addr" ]; then
        echo 'no blustroke device seen; disconnect the phone so the dongle advertises'
        exit 1
    fi
    echo "hold SW1 on the dongle, then press Enter here (keep holding through pairing)"
    read -r _
    timeout 30 bluetoothctl pair "$addr"
    if ! bluetoothctl info "$addr" 2>/dev/null | grep -q 'Bonded: yes'; then
        echo "not bonded; hold SW1 through the whole pairing and try again"
        exit 1
    fi
    echo "bonded: $addr (re-pair the phone when done)"

# Prove the host receives chord modifiers end to end: grab the dongle's keyboard
# node, send right-Alt+Q and Gui+Space through the CLI, and fail unless the
# kernel events arrive. Needs `just dongle-bond` and a free dongle (a connected
# phone stops it advertising).
dongle-chord-check:
    #!/usr/bin/env bash
    set -euo pipefail
    dev=$(ls /dev/input/by-id/usb-blustroke*event-kbd 2>/dev/null | head -1)
    if [ -z "$dev" ]; then
        echo 'no dongle keyboard node; is the USB dongle plugged in?'
        exit 1
    fi
    log=$(mktemp)
    trap 'rm -f "$log"' EXIT
    nix shell nixpkgs#evtest -c timeout 25 evtest --grab "$dev" >"$log" 2>&1 &
    grab=$!
    sleep 3
    cargo run --quiet --bin blustroke -- chord ralt q
    cargo run --quiet --bin blustroke -- chord gui space
    sleep 2
    kill "$grab" 2>/dev/null || true
    wait "$grab" 2>/dev/null || true
    for want in '100 RIGHTALT' '16 Q' '125 LEFTMETA' '57 SPACE'; do
        code=${want% *}
        name=${want#* }
        if ! grep -q "code $code (KEY_$name), value 1" "$log"; then
            echo "missing $name (code $code):"
            cat "$log"
            exit 1
        fi
    done
    echo 'right-Alt+Q and Gui+Space reached the host'

# Paths kept out of the coverage report, shared by both report passes below.
# main.rs is excluded — keep it thin; `just crap` excludes it too. The
# /registry/src/ ignore keeps local and CI reporting the same set when
# CARGO_HOME is relocated. A file-scope variable, not a shell one: `cover` has
# no shebang, so each of its lines runs in a fresh shell.
cover_ignore := 'src/main\.rs|/registry/src/'

# Run coverage with cargo-llvm-cov. llvm-cov, unlike tarpaulin, merges the
# profraw of child processes, so subprocess-based CLI e2e tests actually
# attribute to the code they exercise. Instrument once (--no-report), then
# render both reports from that profdata. Both reports pass `--workspace`:
# without it the report side defaults to the root package and silently drops
# every other member (proto today).
cover:
    mkdir -p target/coverage
    # Drop an earlier run's profraw before instrumenting: --no-report only
    # accumulates, so a removed binary's profile would merge into this report.
    cargo llvm-cov clean --workspace
    # The same runner `just test` gates on. Process-per-test and
    # shared-process are different execution models, and a suite that passes
    # under one can fail under the other with nothing saying so.
    cargo llvm-cov nextest --workspace --no-report
    cargo llvm-cov report --workspace --ignore-filename-regex '{{ cover_ignore }}' \
        --lcov --output-path target/coverage/lcov.info
    cargo llvm-cov report --workspace --ignore-filename-regex '{{ cover_ignore }}' --fail-under-lines 70

# Gate complex, undertested functions via CRAP metric. Needs lcov from `just
# cover` first, and REFUSES a stale one rather than scoring it — see
# `_lcov-stale-reason` below. Threshold 30 is a sane greenfield default; tune
# per repo. `--exclude main.rs` is harmless for libs (where the file doesn't
# exist).
#
# `--workspace` walks each member crate's root recursively, so it also picks up
# the nested firmware workspace; that crate is `no_std` with no host-runnable
# tests, so it is excluded rather than scored as 0% covered. cargo-crap's
# default `--missing pessimistic` scores a function with NO coverage record as
# 0%, and test code has none: llvm-cov instruments what is under test, not the
# suite, so `tests/` and `proto/tests/` are excluded rather than grading test
# helpers.
#
# `--min 30` matched to `--threshold 30` is what makes a green run quiet: the
# table prints only what is at or above the cutoff, so there is nothing to say
# when nothing is wrong, and a red run still names every offender.
crap:
    #!/usr/bin/env bash
    set -eo pipefail
    reason=$(just _lcov-stale-reason)
    if [ -n "$reason" ]; then
        echo "just crap: $reason — run \`just cover\` first" >&2
        echo "  (a source the lcov never saw scores as 0% covered, not as unknown)" >&2
        exit 1
    fi
    cargo crap --lcov target/coverage/lcov.info --workspace \
        --exclude 'src/main.rs' --exclude 'firmware/**' \
        --exclude 'tests/**' --exclude 'proto/tests/**' --exclude '**/*_tests.rs' \
        --min 30 --threshold 30 --fail-above

# Is target/coverage/lcov.info usable against the tree in front of it? Empty
# stdout means yes; any other line names why not. It ALWAYS exits 0 — the exit
# status is not the channel, so a caller that treats a reason as ordinary does
# not also get just's own `error: Recipe ... failed` line. One recipe rather
# than a copied `find`, because two staleness tests that could disagree are
# worse than none.
#
# The set is what `cover` measures plus what exercises it: `src` and `proto`
# are rendered, `tests` and `proto/tests` are the instrument, so a changed test
# moves the coverage of files it never edited.
#
# Why a refusal and not a `cover` dependency: that recipe is minutes of
# instrumented CPU and this gate is seconds, so someone iterating on one
# function's tests must be able to re-read the existing report. The refusal
# says the number would be a lie and leaves paying for a true one to the
# caller.
_lcov-stale-reason:
    #!/usr/bin/env bash
    set -eo pipefail
    lcov=target/coverage/lcov.info
    if [ ! -f "$lcov" ]; then
        echo "$lcov is missing"
        exit 0
    fi
    newer=$(find src tests proto -name '*.rs' -newer "$lcov" -print -quit)
    if [ -n "$newer" ]; then
        echo "$lcov predates $newer"
    fi

# Format code
fmt:
    cargo fmt --all
    cd firmware && cargo fmt --all

# Format check (CI-friendly)
fmt-check:
    cargo fmt --all -- --check

# Check for unused dependencies
machete:
    cargo machete

# Firmware-workspace gates. `cd firmware` first for the same reason `firmware`
# has it: cargo reads `.cargo/config.toml` from the working directory, so the
# `--manifest-path` form silently drops the target and the `-Tlink.x` argument.
# There is no firmware test arm: the crate is `no_std` for a bare-metal target
# and has no host-runnable tests yet.
firmware-fmt:
    cd firmware && cargo fmt --all -- --check

firmware-clippy:
    # No `--all-targets`: the `test` target would need the host `test` crate,
    # which does not exist for `thumbv7em-none-eabi`, so it cannot compile.
    cd firmware && cargo clippy -q -- -D warnings

firmware-machete:
    cd firmware && cargo machete

# Count tests across workspace. `cargo nextest list` reads the suite without
# running it, so the count no longer depends on the runner's output format —
# the old `cargo test` scrape printed `0 tests` under nextest. Ignored tests
# are excluded, like nextest's own summary; a suite that fails to build still
# takes the recipe down under the global pipefail shell.
count-tests:
    cargo nextest list --workspace --message-format json \
        | jq -r '[.["rust-suites"][].testcases[] | select(.ignored == false)] | "\(length) tests"'

# Show top 20 files by line count. `awk NR<=20` and not `head -20`: head exits
# after its 20th line, which SIGPIPEs sort once the listing outgrows the pipe
# buffer, and pipefail would report that 141 as a recipe failure.
file-sizes:
    find . -type f \( -name '*.rs' -o -name '*.md' \) ! -path './target/*' -exec wc -l {} + | sort -rn | awk 'NR <= 20'

# Eject inline tests from Rust files nearing the linecop limit, so they stay
# under it without losing the inline-test workflow. Runs as part of `fix-check`.
# linecop exits 1 whenever the baseline finds anything — the normal case — and
# `--baseline` lists every tracked file at the baseline (Markdown included),
# while ejectest only handles root-workspace `./src/**/*.rs` paths. Capture its
# output ignoring the status and filter to those paths; `check-file-size`
# (plain linecop at 100%) remains the arm that fails on real violations.
eject PCT='90':
    #!/usr/bin/env bash
    set -eo pipefail
    paths="$(linecop --baseline {{ PCT }} --format paths || true)"
    printf '%s\n' "$paths" | awk '/^\.\/src\/.*\.rs$/' | ejectest apply src --files-from - --lenient

# Check for oversized files (fails if any exceed limits)
check-file-size:
    linecop

# Copy-paste gate: fail on any duplicated Rust block across the workspace.
check-dry:
    # jscpd (the Rust port, packaged via qahq in flake.nix) fails on any
    # duplicated block of >=70 tokens, naming both spans. Fix a finding by
    # extracting a shared helper — never by shuffling tokens until the
    # detector loses the scent.
    #
    # `--exit-code 1` is spelled with its value: bare `--exit-code` would
    # swallow the following path argument as its optional code.
    jscpd --no-tips -k 70 -f rust --exit-code 1 src tests proto/src

# Privacy gate: fail on a tracked recording or a tracked text file carrying a
# live Bluetooth address, ADB/USB serial, or Nordic device id. The scan and its
# allowlist of obvious synthetic values live in scripts/privacy-check.sh; the
# policy it enforces is in AGENTS.md.
privacy-check:
    scripts/privacy-check.sh

# Secret gate: gitleaks with its default ruleset over the working tree (tracked
# plus untracked-but-not-ignored), so a key is caught as it is written rather
# than only once it reaches history. Gitleaks is local (regex + entropy, no
# network, no telemetry); the mirroring that keeps it off build output lives in
# scripts/secrets-check.sh. An arm of `just check`.
secrets-check:
    scripts/secrets-check.sh

# Audit the whole git history for committed secrets. Deliberately NOT an arm of
# `just check`: a secret removed from the tree still lives in history, so a
# failing scan would block every commit until that history is rewritten. Run it
# once before publishing, and again after any history rewrite. `--redact` keeps
# findings off the terminal. Not memoized — history is not a file scope.
secrets-history:
    gitleaks git . --log-opts=--all --no-banner --redact

# Dependency audit: advisories, license policy, and dependency bans, over both
# workspaces. Kept out of `just check` on purpose — it fetches the advisory
# database, so it needs network and has no business blocking an offline commit.
# CI runs it in its own job, and `just validate` (in the template repo) runs it
# against a freshly generated project, so deny.toml can't silently rot out of
# schema.
#
# `--hide-inclusion-graph` because the default prints the full inclusion tree
# for every crate it has anything to say about, and a `bans` warning prints one
# per duplicate version in the lock: 693 lines on this repo to say `advisories
# ok, bans ok, licenses ok`. The graph is what you want while chasing one
# finding — re-run without the flag then.
deny:
    cargo deny check --hide-inclusion-graph advisories licenses bans
    cd firmware && cargo deny check --hide-inclusion-graph advisories licenses bans

# List dependencies with newer versions available. Needs network, and is a dev
# aid rather than a gate: an upstream release is not a reason for CI to go red.
# Unrelated to `just outdatty-check`, which is about doc drift inside this repo,
# not dependency versions.
outdated:
    cargo outdated --workspace

# Fetch the official documents this repo cites into the gitignored
# `var/reference/`, pinned by URL and sha256 like the model payloads. The
# tracked `docs/references.md` is the index: what each file answers, where the
# claims that depend on it live, and the pins. Needs network, so it is not a
# `just check` arm. A hash mismatch means upstream changed: review the diff
# before bumping the pin.
references:
    just fetch "https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core-62/out/en/host/security-manager-specification.html" "var/reference/core-6.2-part-h-security-manager.html" "6adb0bed64d801aaa8dbbfe480276714c18292746876b6a1904b1acafe98c272"
    just fetch "https://www.bluetooth.com/wp-content/uploads/Files/Specification/HTML/Core-62/out/en/host/generic-attribute-profile--gatt-.html" "var/reference/core-6.2-part-g-gatt.html" "002ee39efb95fcf2a145b336812fe24a144d0e4efc09faaffc76e5858c91ff4d"
    just fetch "https://docs.zephyrproject.org/3.7.0/doxygen/html/group__bt__conn.html" "var/reference/zephyr-3.7-bt-conn.html" "76185c5cf3f020e39bae0542f01daa8e3d2824d286dfd5080eec61880e9b36f8"
    just fetch "https://docs.zephyrproject.org/3.7.0/connectivity/bluetooth/bluetooth-le-host.html" "var/reference/zephyr-3.7-bluetooth-le-host.html" "3125c6f2048860e6a8194151e70d9654f5f9bc7754036b438c0493fbc072b15e"
    # Nordic's portal 403s with Cloudflare 1009 (country block) from this host.
    # Wired unpinned so the first fetch from an allowed network records the
    # hashes; see docs/references.md.
    just fetch "https://docs.nordicsemi.com/bundle/ug_nrf52840_dongle/page/UG/nrf52840_Dongle/hw_description.html" "var/reference/nrf52840-dongle-hw-description.html" "unpinned"
    just fetch "https://docs.nordicsemi.com/bundle/ug_nrf52840_dongle/page/UG/nrf52840_Dongle/hw_button_led.html" "var/reference/nrf52840-dongle-hw-button-led.html" "unpinned"

# Point git at the tracked pre-commit hook (`.githooks/pre-commit` asserts
# `mmz --is-fresh --tag gate` against the worktree, running nothing of its
# own). The dev shell runs this recipe from shellHook on entry, so a fresh
# clone's first `nix develop` wires the hook and edits to the tracked file
# take effect live (no copy to refresh). Bypass a single commit with
# `git commit --no-verify`.
install-hooks:
    git config core.hooksPath .githooks
    rm -f .git/hooks/pre-commit
    chmod +x .githooks/pre-commit
    echo "installed .githooks"

# Tag a release and push (usage: just release 0.1.0)
release VERSION:
    #!/usr/bin/env bash
    set -eo pipefail
    cargo_version=$(sed -n 's/^version = "\(.*\)"/\1/p' Cargo.toml | head -1)
    if [ "{{ VERSION }}" != "$cargo_version" ]; then
        echo "error: requested v{{ VERSION }} but Cargo.toml is $cargo_version; bump Cargo.toml first" >&2
        exit 1
    fi
    mmz --is-fresh --tag gate
    git tag -a "v{{ VERSION }}" -m "v{{ VERSION }}"
    git push origin "v{{ VERSION }}"

# Pre-PR mutation check — the daily driver. Sweeps only mutants touched by
# this branch's diff against main, so it needs no state file and covers new
# files for free (every line of a new file is "touched"). A surviving MISSED
# mutant is a real assertion gap: a line covered but not pinned.
#
# Parallelism defaults to 3 and is overridden from the environment
# (`CARGO_MUTANTS_JOBS=8 just mutants-diff`). The default is resolved by just's
# `env()` rather than a shell `export`, so it is attached to the one command
# that reads it instead of living in the recipe's whole shell.
mutants-diff *ARGS:
    #!/usr/bin/env bash
    set -eo pipefail
    diff_file=$(mktemp)
    trap 'rm -f "$diff_file"' EXIT
    git diff "$(git merge-base main HEAD)" > "$diff_file"
    CARGO_MUTANTS_JOBS='{{ env("CARGO_MUTANTS_JOBS", "3") }}' \
        cargo mutants --in-diff "$diff_file" {{ ARGS }}

# Full-file mutation sweep — a dev aid, never a gate. Extra args pass through
# to cargo-mutants. File set and excludes come from .cargo/mutants.toml.
mutants *ARGS:
    cargo mutants {{ ARGS }}
