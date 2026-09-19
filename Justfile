set quiet := true

# Shell for every non-shebang recipe line. `-e` aborts the line at its first
# failing command, `-o pipefail` makes a failure anywhere in a pipeline count
# (neither holds in just's default `sh -cu`), so recipes need no per-recipe
# `set -eo pipefail` preamble. No `-u`: recipe bodies interpolate `{{ }}`
# values and read optional env overrides, where an unset name should expand
# empty, not abort. Note that just runs each recipe LINE in a fresh shell —
# a recipe needing one shell across several lines (a variable read back
# later, a `trap`) lives in a `scripts/` script instead. Each module sets its
# own shell: a submodule does not inherit settings.
set shell := ["bash", "-eo", "pipefail", "-c"]

# Keep `#` lines inside a plain recipe in the justfile instead of handing each
# one to its own throwaway shell. Shebang recipe bodies are untouched.
set ignore-comments := true

# This file is the facade. The recipes live in `.just/` by domain, each one
# running from the repo root (`set working-directory := '..'`), and every shell
# body longer than five lines lives in `scripts/`. The wrappers below keep the
# public names exact: docs, CI, the pre-commit hook and mmz's rule identities
# (`just <recipe>` in .mmz/config.yaml) all name them, so a rename would be a
# breaking change for no gain. `just <module> <recipe>` reaches the module
# directly, e.g. `just device click 540 2210` or `just android build`.

mod android '.just/android.just'
mod checks '.just/checks.just'
mod dev '.just/dev.just'
mod device '.just/device.just'
mod dongle '.just/dongle.just'
mod fw '.just/firmware.just'
mod models '.just/models.just'

# List available recipes
default:
    @just --list

# --- dongle ------------------------------------------------------------------

# Type via paired device
type something="hi from blustroke" pause="3": (dongle::type something pause)

# Type a sequence of snapshots in one session
[positional-arguments]
revise +snapshots: (dongle::revise snapshots)

# Pair a fresh dongle (hold SW1 when asked)
pair mac="": (dongle::pair mac)

# Type snapshots, then cut the BLE link mid-typing
[positional-arguments]
cut +snapshots: (dongle::cut snapshots)

# Scan from this host for the dongle advertising
dongle-scan: (dongle::scan)

# Remove this host's bond to the dongle
dongle-forget: (dongle::forget)

# Show the dongle's USB and Bluetooth state
dongle-state: (dongle::state)

# Bond this host to the dongle (hold SW1 when asked)
dongle-bond: (dongle::bond)

# Prove chord modifiers reach the host
dongle-chord-check: (dongle::chord-check)

# --- gates -------------------------------------------------------------------

# Run fixes, then all checks
fix-check: (checks::eject) (checks::clippy-fix) (checks::fmt) (android::fmt) (checks::check)

# Run every gate in parallel via mmz
check: (checks::check)

# Wrap a recipe in mmz for the gate cache
[no-exit-message]
mmz *ARGS: (checks::mmz ARGS)

# Show which gate arms would re-run
status: (checks::status)

# Fail if a source changed without its dependents
outdatty-check: (checks::outdatty-check)

# Re-record the outdatty dependency hashes
outdatty-update: (checks::outdatty-update)

# Regenerate the app's layout asset from xkb data
layouts: (checks::layouts)

# Fail when the layout asset is stale
layouts-check: (checks::layouts-check)

# Run tests only (nextest)
[positional-arguments]
test *ARGS: (checks::test ARGS)

# Run clippy only
clippy: (checks::clippy)

# Auto-fix clippy warnings
clippy-fix: (checks::clippy-fix)

# Format Rust code
fmt: (checks::fmt)

# Check Rust formatting
fmt-check: (checks::fmt-check)

# Check for unused dependencies
machete: (checks::machete)

# Eject inline tests nearing the linecop limit
eject PCT='90': (checks::eject PCT)

# Fail on oversized files
check-file-size: (checks::check-file-size)

# Fail on duplicated Rust blocks
check-dry: (checks::check-dry)

# Fail on tracked device identifiers or audio
privacy-check: (checks::privacy-check)

# Scan the worktree for secrets with gitleaks
secrets-check: (checks::secrets-check)

# Point git at the tracked pre-commit hook
install-hooks: (checks::install-hooks)

# --- firmware ----------------------------------------------------------------

# Build the dongle firmware (debug)
firmware *ARGS: (fw::build ARGS)

# Build the release dongle image
firmware-release *ARGS: (fw::release ARGS)

# Flash an ELF over the Open Bootloader
flash ELF='firmware/target/thumbv7em-none-eabi/release/firmware': (fw::flash ELF)

# Check the firmware workspace's formatting
firmware-fmt: (fw::fmt)

# Lint the firmware workspace
firmware-clippy: (fw::clippy)

# Check the firmware's unused dependencies
firmware-machete: (fw::machete)

# --- Android app -------------------------------------------------------------

# Assemble the debug APK
android-build: (android::build)

# Run the Kotlin JVM tests
android-test: (android::test)

# Compile every Kotlin source set
android-compile: (android::compile)

# Run the Kotlin lint and compile
android-check: (android::check)

# Lint the Kotlin tree with ktlint and detekt
lint-kotlin: (android::lint)

# Fix what the Kotlin linters report
fmt-kotlin: (android::fmt)

# Buzz the phone before an install
android-alert: (android::alert)

# Build and install the debug APK
android-install: (android::install)

# Install the Moonshine probe APK
android-install-moonshine: (android::install-moonshine)

# Render the app headless into var/screens
android-screens: (android::screens)

# Show the devices adb sees
android-devices: (android::devices)

# Follow the app's logcat tags
android-logs: (android::logs)

# Seed the tracked device fixture onto the phone
android-device-fixtures: (device::fixtures)

# --- Android STT probe assets ------------------------------------------------

# Fetch a pinned artifact unless its hash matches
fetch URL DEST SHA: (models::fetch URL DEST SHA)

# Print catalog models as `id role name sha256 url`
android-catalog-files MODEL='default': (models::catalog-files MODEL)

# Vendor the sherpa-onnx libraries and Kotlin API
android-sherpa: (models::sherpa)

# Regenerate the committed hotword vocab assets
android-hotwords-vocab: (models::hotwords-vocab)

# Generate the WAV probe fixtures with TTS
android-samples: (models::samples)

# Fetch the default catalog entry
android-models: (models::models)

# Fetch one catalog entry (or `all`)
android-model MODEL: (models::model MODEL)

# Fetch the Moonshine model set
android-moonshine-models: (models::moonshine-models)

# Push models and fixtures to the app
android-push-models: (models::push-models)

# Push the Moonshine model to the probe app
android-push-moonshine-models: (models::push-moonshine-models)

# One-shot: assets, fixtures, APK and pushes
android-probe: (models::sherpa) (models::samples) (models::models) (android::install) (models::push-models)

# One-shot for the Moonshine probe
android-moonshine-probe: (models::samples) (models::moonshine-models) (android::install-moonshine) (models::push-moonshine-models)

# --- developer aids ----------------------------------------------------------

# Build the project
build *args: (dev::build args)

# Run coverage with cargo-llvm-cov
cover: (dev::cover)

# Gate complex, undertested functions
crap: (dev::crap)

# Name why the lcov report is unusable, if it is
_lcov-stale-reason: (dev::lcov-stale-reason)

# Count workspace tests
count-tests: (dev::count-tests)

# Show the 20 largest Rust and Markdown files
file-sizes: (dev::file-sizes)

# Audit the whole history for secrets (before publishing)
secrets-history: (dev::secrets-history)

# Audit advisories, licences and bans
deny: (dev::deny)

# List dependencies with newer versions
outdated: (dev::outdated)

# Fetch the cited official documents
references: (dev::references)

# Tag a release and push
release VERSION: (dev::release VERSION)

# Mutate only this branch's diff
[positional-arguments]
mutants-diff *ARGS: (dev::mutants-diff ARGS)

# Sweep every mutant in the file set
mutants *ARGS: (dev::mutants ARGS)
