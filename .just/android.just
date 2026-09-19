# Build, lint and install the Android app. The default shell carries JDK 17,
# Gradle 9.7.1 and the SDK, so every recipe runs bare; module recipes run from
# the repo root.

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
