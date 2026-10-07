# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- `proto` crate: the frame codec, the GATT UUIDs, and golden vectors.
- `blustroke type <text>`: a BLE-host CLI that sends text snapshots to the
  dongle; `--dry-run` prints the encoded frame without using the radio.
- `blustroke type <text>...`: several snapshots in one session, sent in order
  after one reset, so append/replace/delete corrections land as the last one.
- Firmware: `0x02 ReleaseAll` and a dropped GATT connection write an all-zero
  HID report, so the host never sees a stuck key.
- `0x04 Reset`: a payload-less frame that clears the dongle's typing shadow,
  so a repeated snapshot types again; `blustroke type` sends it before each
  typing session.
- `0x05 Key`: a two-byte chord payload (HID modifier byte then HID scancode)
  that presses one allowlisted key while holding Ctrl/Shift/Alt. The allowlist
  is Enter, Tab, Escape, Backspace, Delete, the arrows and
  Home/End/PageUp/PageDown; anything else, and the Gui modifier bits, is
  rejected at decode. Pinned by shared golden vectors in the Rust and Kotlin
  codecs.
- Firmware: decodes `0x05 Key` into the HID queue and presses, holds then
  releases it, so a chord never leaves a key or modifier down; the
  `Disconnected` release-all still covers a mid-chord link drop.
- `0x06 Version`: a one-byte protocol version. The dongle exposes it on a
  read-only GATT characteristic (`b17c9a4e-…-b7e3`) whose fixed 4-byte value is
  the encoded `Frame::Version(PROTOCOL_VERSION)` from `proto`; it needs no
  encryption, so the app can read it before bonding. The app reads it once per
  connection and, on firmware older than the version handshake (a missing,
  short or undecodable value, mapped to `0`), keeps the link, text and
  dictation working but disables key sending and shows
  "Dongle firmware is older; run `just flash` to enable Send." `PROTOCOL_VERSION`
  is `1`, on both the Rust and Kotlin sides, and a shared golden vector pins the
  frame.
- Android: the dictation screen sends a `0x05` chord through the live link (or
  a fresh one while stopped), so a dictated message can be submitted without
  touching the PC.
- Android toolchain: a separate `android` dev shell (JDK 17, Gradle 9.7.1, SDK
  build-tools 36.0.0 / platform 36) and a minimal Kotlin `android/` module built
  by AGP 9.4.0; `just android-build` assembles the debug APK and
  `just android-install` pushes it over adb.
- Android STT probe: a streaming sherpa-onnx zipformer transducer fed from
  `AudioRecord` or a WAV, with live partials and per-run RTF, partial-update
  latency and peak RSS under the `BlustrokeProbe` log tag. Native `.so` files,
  the vendored Kotlin API and the model are fetched by pinned, idempotent
  `just android-sherpa` / `android-models` / `android-push-models` recipes into
  gitignored paths; the model is pushed to the device, never bundled.
- Android Moonshine probe: a second application module
  (`com.blustroke.moonshine`) against `ai.moonshine:moonshine-voice:0.1.5`
  (MIT), running the tiny streaming English `.ort` set from a WAV or the mic
  with the same metric line and `BlustrokeProbe` tag as the sherpa probe. It is
  a separate APK rather than a product flavor so the two engines' bundled
  `libonnxruntime.so` cannot clash. The nine-file model is fetched by
  `just android-moonshine-models` and pushed by
  `android-push-moonshine-models`; `android-install-moonshine` and
  `android-moonshine-probe` build,   install and run it.
- Android probes: an unconditional dark theme (`Theme.Blustroke`,
  `android:Theme.Material.NoActionBar`) with a pure-black `windowBackground`,
  black status/navigation bars and `forceDarkAllowed=false`, so both probes
  launch with no white flash and no lit OLED pixels; the partial and metric
  text is explicitly light on black.
- Kotlin proto codec: `android/proto`, a plain `kotlin("jvm")` module mirroring
  the Rust frame codec, US layout and snapshot diff. `just android-test` runs its
  JVM tests, which read the same `proto/testdata/vectors.txt` golden corpus as
  the Rust suite so the two implementations cannot drift; the module needs no
  Android SDK and no device.
- Android BLE transport: an app-side central to the dongle's RX characteristic
  (`DongleLink`) that scans for the service UUID, connects with autoConnect off,
  discovers the RX characteristic and writes frames in 20-byte ATT chunks through
  a blocking `write(bytes)` seam. `FrameTransport`/`LinkSession` hold the pure
  chunking and shadow logic and are covered by JVM unit tests; `just android-test`
  now runs `:app:testDebugUnitTest` as well. A write refused for lack of a bond
  surfaces a "hold SW1" pairing state and retries once after the OS bond. BLE
  permissions are declared for API 29-30 and 31+ and requested at runtime;
  `--ez selftest true` connects and writes one fixed snapshot for a hardware
  smoke test.
- Android foreground dictation service: `DictationService` owns the microphone
  and the sherpa recognizer with `foregroundServiceType="microphone"` and a
  persistent notification with a Stop action. It loads the recognizer off the
  main thread behind a "starting" state, coalesces partials to at most about ten
  snapshots a second, sends one `Reset` when a session opens and a `Text` per
  change, and releases the mic and recognizer with a `ReleaseAll` on stop. The
  screen's Listen toggle starts and stops it and renders the live text and link
  state through a process-local `DictationBus`; the WAV measurement path stays
  in the activity.
- Android dictation screen: a single black, OLED-safe screen with the Listen
  toggle, the live transcript, a status line (engine, model, link, bond),
  on-screen pairing steps that follow the link state, and a clear warning with
  the expected path when the four model files are missing. The WAV probe stays
  reachable under a Debug control.
- Android in-app model download: the sherpa files are pinned in one tracked
  catalog the app parses and `just android-models` reads, so the two cannot
  drift. The app verifies each file's sha256 (a partial file counts as missing)
  and downloads the missing ones over HTTPS with progress, a temporary `.part`
  renamed only after the hash verifies, retryable; `INTERNET` is the only added
  permission and Listen stays disabled until the active model is ready, so a
  fresh install with network and no adb can dictate.
- Android multi-model STT catalog: one tracked catalog generalises to
  `[model <id>]` entries (name, size, mode, language, RTF/RSS, per-file sha256
  and URL); the app keeps one model per `models/<id>`, migrates the old flat
  install and verifies each entry, and a picker lists every entry with Download
  / Activate / Delete, the active one marked and persisted. The default is the
  2023-06-26 int8 transducer; `zipformer-en-fp32` adds a measured-higher-accuracy
  encoder. `just android-models` fetches the default, `just android-model <id>`
  any other, and `android-push-models` pushes every entry.
- Privacy gate: `just privacy-check` (an arm of `just check`, so it runs in the
  pre-commit hook and CI) fails on a tracked audio/capture file or a tracked
  text file carrying a Bluetooth address, an ADB/USB serial, or a Nordic device
  id. The scan lives in `scripts/privacy-check.sh` with a documented allowlist
  of obviously synthetic values, and a `tests/` integration test exercises it
  against a throwaway repo.
- Secret gate: `just secrets-check` (an arm of `just check`) runs gitleaks
  8.30.1's default ruleset — local regex and entropy, no network and no
  telemetry, so a finding never leaves the host — over the working tree,
  mirrored off gitignored build output by `scripts/secrets-check.sh`, with the
  content-addressed `outdatty.lock` allowlisted by path in `.gitleaks.toml`.
  The separate `just secrets-history` audits the whole git history and is
  deliberately left out of the per-commit gate. `gitleaks` joins the dev shell.
- Android Compose shell: `:app` applies the Kotlin Compose compiler plugin
  (`org.jetbrains.kotlin.plugin.compose` 2.2.10) under AGP 9.4's built-in Kotlin
  and hosts a three-destination bottom bar (Dictate, Models, Settings). The
  prototype's semantic tokens are one Kotlin file (`ui/DesignTokens.kt`) driving
  `BlustrokeTheme`'s dark (the default), light and custom schemes; the mode and
  the custom overrides persist in `SharedPreferences`, read synchronously so the
  first frame is already themed. `MainActivity` becomes a thin
  `ComponentActivity` and the old behaviour moves to `DictationController`, so
  the service wiring, model-readiness gate, chord path and WAV probe are
  unchanged. Compose is pinned by BOM 2025.06.01 with `activity-compose` 1.11.0
  and `lifecycle-runtime-compose` 2.9.4 against `compileSdk` 36.
- Android design-token tests: `DesignTokensTest` pins the dark and light palette
  values, custom overrides, hex parsing/formatting and mode resolution.
- Android Dictate screen: the controls row is the status chip (the link/health
  noun only — Linked / Searching / No dongle / No link / Old firmware / No
  model, with a shape+glyph dot that pulses only while audio is live), the
  labeled Listen control (the verb — Listen / Listening / Starting) and an
  icon-only Copy whose app confirmation is skipped on API 33+. A full-height
  transcript follows the bottom only while within ~150px and otherwise shows a
  "Jump to latest (n)" pill; the chip opens a half-height, scrollable metrics
  sheet (link, bond, engine/model, protocol, RTF, peak RSS, partial latency,
  Reconnect). The mapping (chip noun, Listen verb, word delta, copy rule) is
  pure and `:app` JVM-tested; `singleTop` re-fires the launch extras.
- Android dictation metrics: `DictationBus.State` carries the live RTF, peak
  RSS and mean partial-update latency that `DictationService` measures per
  chunk (a 1 s `VmHWM` sample), so the status sheet reads the same values the
  probe logged instead of a second source of truth.
- `0x05 Key`: Caps Lock (`0x39`) joins the chord allowlist in the Rust crate and
  the Kotlin mirror, pinned by a shared golden vector (`0300050039`). Caps Lock
  is a host toggle pressed as a one-shot chord, not a held modifier; the dongle
  must be reflashed — an older image ignores `0x39` at decode.
- Android keycap toolbar: a horizontally scrollable row (Enter, Tab, Shift,
  Ctrl, Caps) with the `i` help button last, sticky Shift/Ctrl (one tap for the
  next key, double tap to lock behind a LOCKED tag), a host Caps Lock toggle
  with a best-effort CAPS ON badge and send-off, and an `i`-held edit mode that
  reorders, adds from the allowlist and removes keys, persisted in
  `SharedPreferences`. The modifier rules and the edit order are pure,
  JVM-tested functions over a `KeybarState`.
- Android Models screen: the Compose destination lists the tracked catalog rows
  with size, mode, language, measured RTF and RAM and each row's live state —
  not downloaded, downloading with percent and bytes, verifying, ready or error
  — the active one marked. Download keeps the existing `ModelDownloader`
  (`.part`-then-rename, sha256) behind a progress bar, a verifying skeleton and
  a retryable inline error; Activate survives a restart, Delete confirms by name
  with the default fallback, Listen keeps its ready gate, and the row mapping
  (state, label, action, delete wording) is pure and `:app` JVM-tested.
- Android Settings, logs and pairing: Settings holds the live pairing row (Pair,
  Forget, the SW1 steps, the old-firmware warning), the Dark-default theme picker
  and a contrast-checked custom editor (a text token below 4.5:1 refused, a
  boundary below 3:1 warned, a derived black/white on-colour), a disabled English
  row, the Logs entry and the Debug heading that now owns the WAV probe; Logs is
  a full-screen, filterable, copyable ring fed by an in-app `LogBus` that never
  carries a bond, an address or transcript text; a once-per-install pairing
  overlay shares the row's SW1 steps. The contrast maths (`ColorContrast`) is
  `:app` JVM-tested, including a failing 4.49:1 pair.
- Android Clear control: an icon-only Clear (≥48 dp, "Clear transcript") next
  to Listen and Copy empties the app transcript and resets the recognizer, the
  queued segment and the dongle's shadow (`ReleaseAll` + `Reset`) without
  stopping dictation or touching host text; the follow/jump state is pure.
- Android key registry: Settings -> Keys adds, edits and deletes custom chord
  keys — a label, a hex HID usage ID and Ctrl/Shift/Alt — beside the named
  defaults; the keybar editor's add list offers every registry entry, and a
  custom key sends its chord with its fixed modifiers combined into the sticky
  bits. The pure `KeyRegistry` validates the label, usage, modifiers and
  duplicates and encodes the SharedPreferences store, JVM-tested; the app-side
  send path (`LinkSession`, the controller and the service) admits a usage only
  when the registry names it.
- Android text commands: Settings -> Commands stores a trigger phrase and an
  ordered list of steps drawn from the key registry — pick a key, toggle
  Ctrl/Shift/Alt (defaulting to the entry's own) and set an optional pause —
  with a per-command enable switch. While dictating, the trailing words of the
  recognized text are matched case- and punctuation-insensitively as they
  arrive; the longer trigger wins a suffix tie, the trigger is removed from the
  snapshot so the dongle's own diff backspaces it, and the steps then play as
  `0x05` chords in the same session, each atomic. Each completed trigger fires
  once: a partial that extends the fired words maps through the correction, so
  a later complete trigger in the same utterance is a new occurrence and
  fires, while a revision that rewrites the fired text never re-fires it; an
  endpoint or Clear starts fresh. The pure `CommandStore`, matcher and plan are
  `:app` JVM-tested,
  persistence lives beside the registry, a damaged store is dropped rather
  than crashing, and the `sendcommand` extra types a phrase and runs the same
  path screen-less for an adb test.
- Android keybar commands: the keybar editor's add list offers each configured
  text command beside the registry keys, and a command item renders as a
  labelled, secondary-tinted keycap. Tapping it plays the command's steps
  through the same path the spoken trigger uses — the atomic `0x05` chords
  with their pauses, no trigger text typed and the dictation shadow untouched —
  over the service's live link while listening, else a transient session on the
  screen's own link, so the release guarantees are shared. The persisted bar
  list carries a command as an `@command-N` reference: an older build drops
  just the command items, and a reference whose command was deleted is dropped
  at load without breaking the rest of the bar. The item model, editor catalog,
  resolution and codec are `:app` JVM-tested.
- Android global command words: Settings -> Commands carries an optional
  pre-word and post-word over the whole command list. A command that uses a
  side accepts the phrase `pre trigger post`, the effective phrase is matched
  as one trailing suffix (the longest still wins), and the whole phrase is
  removed from the snapshot before the steps play; `matchCommand` returns the
  effective words so the fire-once latch anchors on exactly that phrase. Each
  command toggles the pre- and post-word independently, defaulting on, and an
  empty global word leaves that side inert for everyone. The store codec grew a
  leading `words` record and two opt-out fields per command; a command record
  from the previous build decodes with both sides on, and a damaged word header
  falls back to an off side. The matcher, codec and migration are `:app`
  JVM-tested.
- Firmware: the boot is visible. The moment the host stack is seeded and about
  to advertise, LD1 green gives a short, fast double blip (40 ms on, 60 ms
  off), sharing the pin with the clear confirmation through a lock held only
  for one pin write. If the seed handshake is still failing 12 s in, the
  otherwise unused red channel (`P0.08`) pulses slowly (300 ms on/off, three
  pulses) while the probe keeps retrying, so a stalled radio shows itself
  instead of waiting silently forever. The `stage-blink` Cargo feature (off by
  default) rebuilds the diagnostic ladder used on the dead-radio boot: longer
  150 ms pulses with green 1-3 after embassy init / MPSL init / the SDC build,
  green 4-5 around the bond-store read, red 1 entering the GATT loop and red 2
  after the seed, groups separated by a 1.2 s gap.
  `just firmware-release --features stage-blink` builds it.
- `0x07 ClearBond`: a payload-less frame that clears the dongle's stored bond
  from the app, through the same bonded-and-encrypted write gate and the same
  clear path as the SW1 long press (RAM, flash and the three green blinks).
  `PROTOCOL_VERSION` is `3` on both sides, and the app's Forget sends it only
  when the `0x06` read says the firmware can decode it; version `0`-`2` gets
  the "update firmware first" message instead of a dropped frame. The frame is
  pinned by the shared golden vectors.
- Android diarization, opt-in in Settings -> Diarization: the offline
  pyannote + ERes2Net bundle (41 MB, fetched like a model) diarizes each
  finalized segment on its own worker, a session book keeps speaker numbers
  stable across segments, and the Dictate transcript colors each word by
  speaker. The switch is refused when the stack would exceed 75% of the
  device's available memory; the cap is 2-8 and the eight colors are
  contrast-checked. **Copy diarization** and **Save diarization** join the
  Dictate overflow with `text` and `json` formats on the session clock.
  Design, costs and the Honor measurement: docs/android-diarization.md.
- Android: recognizer results carry a word timeline beside the transcript
  (per-word times, speaker labels when diarization is on), and
  `just android diarize-probe` measures the bundle headlessly over a fixture.
- Android diarization quality: the engine is a choice (CAM++, ERes2Net, TitaNet,
  WeSpeaker) with per-bundle tuning, the speaker book no longer merges distinct
  voices, a late pass labels its own segment, the last twenty seconds recolor
  the latest utterances, **Re-diarize…** re-runs the whole stored recording,
  and the diarizer's runs attribute any engine's words — token times where
  reported, per-run decodes otherwise — with concurrent runs labelled
  overlap/uncertain and a 0.2 s run floor so a 0.3 s interjection is a turn.
- Android recorded sessions: every Listen session is written to app-private
  storage (PCM audio plus a JSON sidecar) by default, and the Sessions tab
  opens, continues, renames and deletes them, singly or all at once; re-diarizing
  reads the whole stored recording. Layout, privacy and the Honor's measured cost:
  docs/android-sessions.md.

### Changed

- Dev recipes are namespaced by module: `just android build`, `just android
  test`, `just dongle scan`, `just fw release`, `just device fixtures`. The
  old `android-*`, `dongle-*` and `firmware*` names are gone.
- Pairing is owned by the dongle but started by the app: `PROTOCOL_VERSION`
  `4` adds a one-byte pairing state (`…b7e4`, read+notify), the app's only
  bond source, and a control characteristic (`…b7e5`) taking
  DISARM/RESUME/ARM. Holding SW1 with the app armed opens the window and
  latches the dongle's bondable flag; the app then calls `createBond()` once
  while it is open, so fresh pairing uses Android's single system dialog with
  no consent step stacked on top. A peripheral Security Request remains only
  for resuming a stored bond. The app no longer sleeps before or retries
  `createBond()`, every wait is a notification with a deadline, and "Bonded"
  appears only after the dongle reports bonded and serves a probe write. The
  window closes after 30 s so Android cannot stay in "bonding", a one-sided
  phone record is reported with a Bluetooth-settings action, and the pairing
  card counts the window down with a Cancel that drops the dongle's arm.
- Kotlin gates: `just check` now lints with detekt beside ktlint
  (`just lint-kotlin`) and compiles every source set with
  `allWarningsAsErrors` (`just android-compile`), entering the android shell
  itself so the check still runs without the SDK installed; `just android-check`
  runs both by hand, and CI gained a dedicated Android job for the JVM tests.
  Both CI jobs that run Gradle now cache `android/.gradle` — the wrapper
  distribution and the dependency/build caches — keyed on the build scripts, so
  a run re-downloads only what changed. The first detekt run removed a handful
  of dead members and an unused
  `validate` parameter pair, and `detekt.yml` keeps only rules the tree
  satisfies — the complexity metrics stay off because the process owners and
  Compose screens are deliberately large. Vendored sherpa code stays excluded.
- Kotlin: every module now compiles with `allWarningsAsErrors` and ktlint lints
  the tree. `just lint-kotlin` is a `just check` arm that runs without the
  Android SDK, `just fmt-kotlin` fixes what it reports, and `just android-check`
  chains the lint with a compile of every source set. The two dead
  `Mods.fromBits(...) == null` checks disappeared with the first strict build,
  and `.editorconfig` turns the test-name and Compose-naming conventions on and
  disables the rule for the vendored sherpa API; the one-time format touched the
  Kotlin tree.
- Android profiles: the single recognized language is now an ordered list. A
  profile resolves its model against the whole list — a pin wins only when it
  covers every entry, otherwise the entry covering the most of them wins with
  the catalog default breaking a tie, so dictation falls back to the first
  language — and the editor shows add/remove/reorder controls plus a note
  naming the languages the chosen model cannot switch to. An empty list still
  means Any, an explicit activation must cover every listed language, and an
  older one-tag store migrates to a one-language list.
- Android profiles: the app creates none of its own. A fresh or cleared
  install starts with an empty profile list and dictates with the global model
  choice (the catalog default when unset) and US English; the profiles list
  shows an empty state and the first profile the user adds is seeded with the
  model currently in force. An existing profile store is left untouched.
- Dev tooling: `just test` and `just cover` run the suite through
  cargo-nextest, so a green gate prints its summary instead of one line per
  passing test, and both share one output level from `.config/nextest.toml`.
  `just count-tests` reads nextest's JSON listing; the `just nextest` dev-aid
  recipe is gone.
- Dev tooling: `just crap` prints only rows at or above the threshold and
  refuses an lcov older than the sources instead of scoring it; `just deny`
  hides cargo-deny's inclusion graph; `just mmz` no longer adds just's own
  failure line above the real one.
- `0x05 Key`: the chord key check is structural in both codecs — usage
  0x01-0xFF except the modifier usages 0xE0-0xE7, with the left-hand modifier
  mask and the payload-length rule unchanged — and the named defaults stay as
  `DEFAULT_CHORD_KEYS` for the UI's grouping. A shared golden vector pins F5
  (0x3E). The flashed firmware still carries the old allowlist and rejects
  off-default usages, so the dongle must be reflashed (`just flash`) before a
  custom key works on hardware.
- Repo hygiene: `firmware/src/ble` is a module directory (GATT table, pairing
  window, frame drain) instead of one file, and the Markdown cap carries a
  recorded 300-line ceiling for the living docs — changelog, roadmap, agent
  instructions and Android README — so appending to them needs no shaving.

### Fixed

- Pairing prompt: the firmware asked for security twice at connection setup —
  once at connect for a stored bond and again from the pairing window when SW1
  was held — so Android showed two pairing dialogs. The window now only flips
  `bondable`, the connect-path request runs only with the button up (silent
  resumption for a returning peer), and the app's `createBond()` is the single
  initiator, so a fresh pair prompts once.
- Android pairing: Settings -> Pairing -> Pair now now completes an unbonded
  peer's bond itself. `connectPairing()` runs the SW1 pairing flow after a ready
  connection instead of leaving an unencrypted link whose first write was
  refused; an ordinary sender keeps the lazy path and pairs on the first
  refused write, unchanged.
- Android dictation: send the current recognizer segment — `Reset` at each
  segment boundary, `Text` for the segment — instead of a whole-transcript
  snapshot, so dictating past `MAX_TEXT_LEN` no longer makes the dongle
  backspace and retype the line. Segments are bounded by a 10 s endpoint rule
  (`SherpaSession.MAX_SEGMENT_SECONDS`) and a pathological overrun is split at a
  word boundary with a logged error, never truncated to a tail window; a link
  drop resends the current segment.
- `blustroke type`: frames longer than one ATT write are now sent in 20-byte
  chunks, so a snapshot of several sentences reaches the dongle instead of
  failing with `Operation is not supported`.
- Android dictation: the uppercase English tokenizer's result is lowercased and
  put into sentence case once, at the source, by the pure `CaseNormalizer`
  (capitalising sentence starts and the pronoun `I`), so the transcript and the
  typed text agree instead of typing `THE QUICK BROWN FOX` verbatim.
- Android pairing: the Pairing card's bond line and Forget action came from the
  live GATT link, so after stopping dictation (the service closes its link) a
  still-bonded dongle read "No dongle / Not bonded" and Forget vanished until
  the next connect. The card now reads Android's bond list (`hasDongleBond`,
  matched by the dongle's GAP name), shows "No link / Bonded" while idle, and
  keeps Forget available; `forget()` already connects on demand to send the
  clear-bond frame.
- Pairing outside the SW1 window: a pairing the dongle completed without
  bonding (`PairingComplete { bond: None }`, so it stored nothing) still left
  Android holding the derived key it reported as "Bonded", and the lie only
  surfaced on the first refused write. `requestPairing()` now proves the link
  with a `Ping` write — the dongle serves a write only to a bonded, encrypted
  peer — and reports "the dongle stored no bond; forget it in Bluetooth
  settings, hold SW1 and pair again". Dropping the link at pairing completion
  was tried and reverted: it wedges Android's bond state at `BOND_BONDING`
  until Bluetooth is toggled. The wait now detects a `BOND_BONDING` that
  outlives 20 s and says to toggle Bluetooth instead of waiting out the
  timeout.
- Android pairing timing: `createBond()` fired once, immediately after the
  "Hold SW1" prompt, so a button pressed a moment later missed the window and
  the attempt failed after the full 45 s wait; it also fires the OS dialog and
  the SMP exchange the instant it is called, so a tap before the button was
  down completed the pairing with the window closed — Android kept the derived
  key, the dongle stored nothing, and the `Ping` proof rejected it. The first
  request now waits 6 s after the prompt, `awaitBond` re-asks every 2.5 s while
  the state is `BOND_NONE` and re-proves on a fresh connection, and a second
  Pair tap while one attempt runs is refused instead of racing it.
