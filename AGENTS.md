# blustroke

## Agent Rules

- See and use [Justfile](Justfile). Add any repeatable and regular operations there.
  `set shell` already gives every recipe line `bash -eo pipefail`, so a new recipe
  needs no `#!/usr/bin/env bash` + `set -eo pipefail` preamble. just runs each line
  in a fresh shell though — add a shebang only when the body needs one shell across
  lines (a variable read back later, a `trap`).
- At the end ensure that `just fix-check` is green.
- Tests: inline `#[cfg(test)]` units; CLI/integration in `tests/` (`assert_cmd` + `predicates`). `just fix-check` auto-ejects inline tests from oversized files via `ejectest`.
- Coverage and CRAP gates run separately (CI + `just validate`): `just cover`
  then `just crap`. `just cover` uses `cargo-llvm-cov` (not tarpaulin) — it
  merges child-process profraw, so subprocess-based e2e tests attribute
  correctly. If `just crap` flags a function, add tests or reduce its
  branching — don't raise the threshold to dodge it.
- Every arm of `just check` is `just mmz <subgate>`:
  [mmz](https://github.com/mlavrinenko/mmz) skips arms whose declared inputs are
  unchanged since they last passed, so a new or retargeted gate needs its rule in
  [.mmz/config.yaml](.mmz/config.yaml) — an unmatched command is a hard error, not
  a silent skip. Don't wrap `just check` arms in `chronic`: a cache hit is already
  quiet, and a miss must stream its output.
- Be careful with the context. Omit non-necessary command outputs using `chronic` or `grep`.
- [outdatty.yaml](outdatty.yaml) couples sources to dependents. When `just check`
  reports drift, update the listed dependents, then run `just outdatty-update`
  to re-confirm. Add a group whenever you introduce files that must stay in sync.
- `just check-dry` (jscpd) flags duplicated Rust blocks of >=70 tokens. Fix
  a finding by extracting a shared helper — never by shuffling tokens until
  the detector loses the scent.
- `just check-file-size` (linecop) caps Rust at 500 and Markdown at 200. A
  module at the cap splits along its real seams — `firmware/src/ble/` is one —
  instead of shaving; the living docs (CHANGELOG, ROADMAP, AGENTS, the Android
  README) carry a recorded 300-line override in
  [.linecop.yaml](.linecop.yaml), with the policy spelled out in
  CONTRIBUTING.md's File Size Limits section.
- `just deny` (cargo-deny: advisories, licenses, bans) is not in `just check` —
  it needs network. Run it after touching dependencies. Widen `deny.toml`'s
  allow-list deliberately; never to silence a finding. `just outdated`
  (cargo-outdated) is network-bound too and reports newer upstream releases;
  it is a dev aid, never a gate.
- `just nextest` runs the suite under cargo-nextest for readable output and
  per-test isolation. It skips doctests, so `just test` — not nextest — remains
  the gate and the command `just cover` instruments.
- `firmware/` is its own Cargo workspace (`no_std`, `thumbv7em-none-eabi`), so
  root `cargo --workspace` commands deliberately do not build it. The dev shell
  supplies the cross `rust-std` via rust-overlay, pinned to the same rustc as
  nixpkgs, and `LIBCLANG_PATH` for the `bindgen` step in `nrf-sdc-sys`/
  `nrf-mpsl-sys`. Build with `just firmware` (debug) or `just firmware-release`;
  both `cd` first, so `firmware/.cargo/config.toml` applies, and `just flash`
  builds and writes the release image. `memory.x` reserves the PCA10059 Open
  Bootloader (app at `0x1000`, ending `0xDE000`) and the two pages below it
  (`0xDE000..0xE0000`) for the persisted bond. Flash with `just flash` while the
  dongle is in DFU mode. On boot the firmware blips LD1 green twice (40 ms on,
  60 ms off) the moment the host stack is seeded and about to advertise, shared
  with the SW1 clear confirmation through a lock held only for one pin write;
  if `wait_for_seeded` is still failing 12 s in, the unused red channel
  (`P0.08`) pulses slowly (300 ms on/off, three pulses) while the seed probe
  keeps retrying. `just firmware-release --features stage-blink` swaps the blip
  for the diagnostic ladder — green 1-3 after embassy init / MPSL init / the
  SDC build, green 4-5 around the bond-store read, red 1 entering the GATT
  loop, red 2 after the seed, 150 ms pulses and a 1.2 s gap between groups;
  the production image carries none of it. Its gates are separate `just check`
  arms (`firmware-fmt`, `firmware-clippy`, `firmware-machete`); `just deny`
  covers both workspaces.
- Eating your own dog food: the tool should use itself if applicable.

## Android

`android/` holds the phase-4 STT probes, kept out of the Rust workspace. `app`
(`com.blustroke.app`) is the sherpa-onnx probe: a streaming zipformer transducer
fed from `AudioRecord` or a WAV, with live partials and per-run RTF, partial
latency and peak RSS logged under `BlustrokeProbe`. `moonshine`
(`com.blustroke.moonshine`) is the Moonshine Voice probe
(`ai.moonshine:moonshine-voice:0.1.5`, MIT) with the same UI, metric line and
extras. It is a separate application module, not a product flavor, because both
engines package a `libonnxruntime.so`; one module per engine avoids the
duplicate-native-library clash without `pickFirsts`. `proto` is a plain
`kotlin("jvm")` module (no Android plugin, no SDK, no device) that mirrors the
Rust `proto` crate's frame, layout and diff; `just android-test` runs its JVM
tests, which read the same `proto/testdata/vectors.txt` golden corpus the Rust
suite reads, so the two codecs cannot drift. That recipe also runs `:app`'s JVM
tests for the BLE chunking and session logic, which need no device: `app` carries
the BLE central (`DongleLink`) that scans for the dongle's service UUID,
connects with autoConnect off, discovers the RX characteristic and writes proto
frames as 20-byte ATT chunks behind a blocking `write(bytes)` seam. BLE
permissions are declared for API 29-30 (`BLUETOOTH`/`BLUETOOTH_ADMIN`,
`ACCESS_FINE_LOCATION`) and 31+ (`BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`) and
requested at runtime; scanning on API 29 also needs the system location toggle
on. `DictationService` owns the mic and recognizer as a `microphone` foreground
service with a Stop notification: it loads the recognizer off the main thread
behind a "starting" state, coalesces partials to about ten snapshots a second,
and releases the keys on stop; the uppercase zipformer tokenizer's result is
lowercased and put into sentence case once by the pure `CaseNormalizer` at the
source, so the transcript and the wire carry identical case; the screen's
Listen toggle drives it and renders
live text and link state through a process-local `DictationBus`. The shipping
UI is a Jetpack Compose shell (`ui/`, `BlustrokeTheme`) with a three-destination
bottom bar — Dictate, Models, Settings — over the prototype's semantic tokens in
one Kotlin file (`ui/DesignTokens.kt`): dark is the default, with light and a
persisted custom palette read synchronously so the first frame has no white
flash. The Dictate screen is one controls row — the status chip (the link/health
noun: Linked / Searching / No dongle / No link / Old firmware / No model, its
dot pulsing only while audio is live), the labeled Listen control (the verb:
Listen / Listening / Starting), an icon-only Clear and an icon-only Copy — over
a full-height transcript that follows the bottom only while the user is already
within ~150px
of it, showing a "Jump to latest (n)" pill otherwise; tapping the chip opens a
half-height, internally scrollable metrics sheet (link, bond, engine/model,
firmware protocol, RTF, peak RSS, partial latency, Reconnect) fed from the same
`DictationBus`, whose `State` now carries the live metrics the service measures.
Clear empties the app transcript and starts a fresh typing session — the
service resets the recognizer and its queued segment, and `LinkSession.clear()`
sends `ReleaseAll` then `Reset` over the live link (the screen's own while idle)
so the dongle's shadow is dropped and no key stays held — without stopping an
active dictation and without touching text already typed on the host, because
`Reset` clears only the dongle's shadow; the follow/jump state is the pure,
JVM-tested `TranscriptFollow`, so a clear also drops the jump count.
The keycap toolbar is a horizontally scrollable row — Enter, Tab, Shift, Ctrl
and Caps by default, with the `i` button last so it scrolls off a full bar.
Shift and Ctrl are sticky: one tap applies the modifier to the next key only (a
subtle highlight), a double tap keeps it on (a LOCKED tag), and the active bits
fold into the same `0x05` chord, a locked modifier surviving one key. Caps is a
host toggle, not a local latch: a tap sends `0x39` and shows a durable CAPS ON
badge whose send-off action flips it back, a best-effort belief because the
phone cannot read the host state. Tapping `i` opens a three-line tooltip in
plain words; holding it about half a second enters edit mode — reorder, add
from the key registry, remove — left through Done, the scrim, Escape or another
hold, with the visible key set and order persisted in `SharedPreferences`. The
add list offers every registry entry, so a custom key joins the bar and sends
its chord, its fixed modifiers folded into the sticky bits. A configured
command joins the add list too and renders as a labelled, secondary-tinted
keycap: tapping it plays the command's steps — no trigger text, the dictation
shadow untouched, the same atomic chords and release rules — over the service's
live link while listening, else the screen's own transient session. The list
persists a command as an `@command-N` reference, dropped at load when its
command was deleted without breaking the remaining items. The
modifier rules and edit order are pure functions over a `KeybarState`, covered
by `:app` JVM tests. The Models destination lists each catalog entry with its
live state (not downloaded / downloading with percent and bytes / verifying /
ready / error), its size, mode, language, RTF and RAM, and offers Download,
Retry, Activate and a confirmed Delete, with the active entry marked; the
mapping is pure and JVM-tested and deletion still falls back to the default.
Settings holds the pairing row (Pair, Forget, the SW1 steps and the
old-firmware warning), the Dark-default theme picker with a contrast-checked
custom editor (a text token below 4.5:1 is refused, a boundary below 3:1 is
warned, and a derived on-colour is clamped to black/white), a Keys card that
adds, edits and deletes custom registry entries (label, hex usage ID,
Ctrl/Shift/Alt) beside the fixed defaults, a Commands card whose list enables,
adds, edits and deletes text commands — a trigger phrase plus ordered
pick-a-key steps with Ctrl/Shift/Alt toggles (defaulting to the entry's own)
and an optional pause — where a trigger that trails the recognized text is
matched case- and punctuation-insensitively as it arrives, the longer trigger
wins a suffix tie, the trigger is removed from the snapshot so the dongle's
diff backspaces it, and the steps then play as `0x05` chords once per completed
trigger — an extending partial is new text, so a later trigger in the same
utterance fires, while a revision that rewrites the fired text never re-fires
it; the pure
`CommandStore`, matcher and plan are JVM-tested and a damaged store is
dropped, a disabled English
row, the Logs entry and a Debug heading that now carries the WAV probe; Logs is
a full-screen, filterable, copyable ring buffer fed by an in-app `LogBus` that
mirrors every log point while never carrying a bond, a device address or any
transcript text, and a once-per-install pairing overlay shares the row's steps.
The colour maths (relative luminance, contrast ratio, derived on-colour) is a
pure object with `:app` JVM tests. Creating the activity with `singleTop` and handling
`onNewIntent` re-fires the `autolisten` / `sendchord` / `sendcommand` /
`selftest` extras without a force-stop. A chord is a `0x05` frame through the service's live link while
listening (else the screen's own link), and the app-side send path admits a
usage only when the registry names it: the proto check is structural, the app
is the gate, and the flashed dongle must be reflashed (`just flash`) before an
off-default usage is accepted. On discovery the app
reads the dongle's read-only `0x06` version characteristic (`…b7e3`, no bond
needed) once per connection: `0` (missing/short/undecodable, i.e. old firmware)
shows the `just flash` warning line but keeps link, text and
dictation working, while `>= 1` changes nothing. The models are pinned
by sha256 in one tracked catalog
(`android/app/src/main/assets/model-catalog.txt`): `[model <id>]` sections carry
a display name, size, mode, language and measured RTF/RSS, and `file <role>
<name> <sha256> <url>` lines; the app parses it and the Justfile's
`android-catalog-files` / `android-models` / `android-model` recipes read it, so
they cannot drift. Each entry's files live in
`getExternalFilesDir(null)/models/<id>`; on launch the app migrates a legacy
flat install into the default entry's directory, verifies every entry, and lets
the user download, activate and delete through the picker. The active choice
survives a restart in SharedPreferences, deleting the active entry falls back to
the default, and Listen stays disabled until the active entry hashes clean; an
in-app HTTPS download (progress, a `.part` renamed only after the hash verifies,
retryable, `INTERNET` only) means a fresh install with network and no adb can
dictate. The `download` extra drives the active entry's flow screen-less for
testing. The default is the 2023-06-26 int8 transducer; the higher-accuracy
option is its fp32 encoder.
`just android-build`
assembles both debug APKs, and `just android-install` /
`android-install-moonshine` push one over adb. Assets are fetched by pinned,
idempotent recipes and never committed: `just android-sherpa` (the sherpa-onnx
v1.13.8 `.so` files into `app/src/main/jniLibs/` and the vendored Kotlin API),
`just android-models` (the default catalog entry, read from the catalog, and a
generated `sample.wav` into `models/sherpa/`), `just android-model <id>` (any
other entry, `all` for every one), `just android-moonshine-models` (the
nine-file tiny streaming English `.ort` set into `models/`), and the
`android-push-*` pushes to each app's external files dir; `android-probe` /
`android-moonshine-probe` chain fetch, install and push. See [android/README.md](android/README.md). That shell pins JDK 17 and Gradle 9.7.1 and composes the SDK
with `androidenv.composeAndroidPackages` — build-tools 36.0.0 and platform 36
only, not `androidenv.androidPkgs`, whose defaults add the emulator, NDK, CMake
and five platforms. `nix build .#androidSdk` keeps the realized SDK from being
garbage-collected, and the shell sets `GRADLE_OPTS` with
`android.aapt2FromMavenOverride` pointing at the SDK's `build-tools/36.0.0/aapt2`
because AGP's Maven aapt2 is glibc-linked and cannot exec on NixOS. Android is
deliberately not an arm of `just check` (the SDK is large and Gradle needs the
network); the `android` mmz scope exists only so a source-only edit still busts
`just outdatty-check`, which pairs `android/` with this file and `ROADMAP.md`.

## Privacy

This repository is published. Never commit recordings of real speech,
transcripts of real speech, voice samples, or device identifiers (phone ADB
serials, Bluetooth addresses, USB serials). Test audio must be synthetic and
reproducible from a recipe; the `sample.wav` under `android/models/` is
generated, not recorded. Models and native libraries stay in gitignored
directories, fetched by pinned URL and hash. Anything captured on a device
lives under the app's external files dir and is never copied into the tree.
`just privacy-check` (an arm of `just check`, so it runs pre-commit and in CI)
enforces the identifiers and containers: it fails on a tracked audio/capture
file, or a tracked text file carrying a Bluetooth address, an ADB/USB serial,
or a Nordic device id, with a documented allowlist of obviously synthetic
values (the all-zero MAC, example serials) in `scripts/privacy-check.sh`.
`just secrets-check` (also a `just check` arm) runs gitleaks' default ruleset
over the working tree; gitleaks is fully local — regex and entropy, no network
and no telemetry — so a finding never leaves the host. Its one deviation from
the default is the path allowlist for the content-addressed `outdatty.lock` in
`.gitleaks.toml`. `just secrets-history` audits the whole git history out of
band: run it before publishing and after any history rewrite, never as a
per-commit gate.

See [CONTRIBUTING.md](CONTRIBUTING.md) for project conventions and code standards.
