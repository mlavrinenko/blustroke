# blustroke roadmap

Speak to your phone, and any PC types it. A USB dongle enumerates as a plain HID
keyboard; the phone does the speech-to-text and streams text to it.

    phone (Kotlin, sherpa-onnx)  --BLE-->  dongle (Rust, embassy, nRF52840)  --USB HID-->  host

## Shape

- The only shared contract is the BLE wire protocol in `proto/`: a `no_std`
  crate with the frame codec, the diff engine, the layout abstraction, and
  golden vectors. The phone sends UTF-8 text snapshots; the dongle holds the
  shadow text and types the minimal correction (longest common prefix, then
  backspaces, then the new tail). Snapshots heal packet loss and make the
  dongle testable from any BLE terminal. A device whose layout is not US plans
  that correction on the phone and sends it as `0x05` key presses instead: the
  dongle cannot carry every host table, but `android/proto` already mirrors the
  planner the app already tests.
- Opcodes: `01` text, `02` release-all, `03` ping, `04` reset, `05` chord (a
  modifier byte then a scancode), `06` version (one byte, read-only on the
  dongle so the app can gate old firmware), `07` clear-bond (payload-less; the
  dongle forgets its bond as the SW1 long press does). Chords allow Enter, Tab,
  Escape, Backspace, Delete, the arrows, Home/End/PageUp/Down, Caps Lock and
  every HID modifier bit (protocol 2): Ctrl/Shift/Alt left and right, both Gui
  keys, so Super+Space works and a table can reach `AltGr`.
- The Kotlin side of that contract is `android/proto`, a plain `kotlin("jvm")`
  module mirroring the Rust frame codec, layout tables and diff engine. Both
  suites read the one `proto/testdata/vectors.txt` corpus (`just android test`
  for Kotlin), so the two codecs cannot drift silently.
- `char -> [Stroke]` is a trait; `Stroke = Key(scancode, mods) | SwitchLayout(key)`;
  the app's tables are generated from xkb into `layouts.txt` (us, ru, de, fr,
  es), the Kotlin codec's `UsEnglish` mirror reads the generated `us`, and the
  Rust planner keeps its own US table the firmware compiles in. HID scancodes
  are physical positions and the host layout decides the character, so
  arbitrary Unicode is a per-layout problem by construction, not a bug to fix
  later.
- Rust where it runs natively: firmware, host CLI, protocol. The app is Kotlin
  because the STT engine ships as an Android library; the boundary is the
  protocol, not a shared runtime.

Open work is tracked as MindTape tasks in `tasks/`; this file stays the durable
map and points at the task that owns each open decision.

## Pinned stack

Firmware — nRF52840 (PCA10059), `thumbv7em-none-eabi`, `no_std`:

- `embassy-nrf` and friends pinned to git `1d63d773f6e3bf634e75b8a5db4d8060b78ca213`
  (`nrf-pac` rev `4499375510e2fdb3a5426911beb846d8d2dbbb80`). The 0.11.0 tag is
  missing the nRF52840 USBD Erratum 199 workaround and the OUT-endpoint double-arm
  fix, both required for a reliable typer.
- `nrf-sdc` `=0.4.0`, `nrf-mpsl` `=0.4.0`. Vendored Nordic SDC blob
  (`LicenseRef-Nordic-5-Clause`); verified byte-identical to nrfxlib v3.4.0.
- `trouble-host` `=0.8.0`, `bt-hci` `=0.10.1`, features `peripheral`, `gatt`,
  `security`, `serde`. Not `security-p256-cortex-m4`: pairing is rare, so the
  portable `p256` is fine and we skip a 2021 alpha that vendors C/asm.
- `embassy-usb` 0.6 HID class, 8-byte boot-keyboard reports via
  `HidWriter::write` (never `write_serialize`).
- Flashing: `nrfdfu` 0.2.1 pinned to `8a8e0adda6b0f44cf1ba9aee62c62a67df335137`,
  built from source in the flake; the Open Bootloader at `0xE0000` gives us DFU
  with no SWD probe.

App — Android (Honor BMH-AN10 first), Kotlin:

- `sherpa-onnx` v2.0.3, Apache-2.0, AAR built from the pinned release tarball
  (no Maven artifact); forked from the upstream Android streaming sample:
  `OnlineRecognizer` for live drafts, with the `OfflineRecognizer` path
  arrived at through `OfflineSession` and `OfflineQueue`.
- Default bundled model: streaming zipformer English 2023-06-26 int8 (~73 MB).
  Other models are a GUI download. A `SttEngine` seam keeps Moonshine Voice
  (MIT, Maven) available as a second engine.
- Foreground service + permanent notification, a listen on/off toggle, and
  in-app pairing instructions.

## Security model

- One bond, one phone. LE Secure Connections, Just Works (no display/keypad, so
  no MITM protection is possible; a fixed PIN would be theater).
- The dongle owns the bond, the app starts the fresh pair: a state on `…b7e4`
  (read+notify) and DISARM/RESUME/ARM on `…b7e5`; holding SW1 opens the
  window the app pairs in, and long-press clears bonds. Clearing the dongle's
  bond from the app, without SW1, is `tasks/clear-the-dongle-bond-from-the-app.typ`.
- GATT writes require `is_bonded_peer() && security_level()?.encrypted()`
  ourselves — trouble's `EncryptionRequired` also accepts unauthenticated
  Just Works.
- The security-manager RNG is seeded by the control task before any pairing can
  start; we must always poll it, and guard against advertising before it has
  run. Bonds are never logged (trouble's `Debug`/`Display` print the LTK).
- Accepted risk: the LESC ECDH keypair is stable for the whole boot (fresh each
  boot, from the hardware-RNG seed). No forward secrecy across multiple pairings
  in one boot and cross-pairing linkability. Irrelevant for a single-bond
  personal dongle; revisit if multi-bond ever ships.
- Licensing: `deny.toml` deliberately allows `LicenseRef-Nordic-5-Clause` and
  `BSD-3-Clause` (`nrf-pac`), each with a comment. trouble's
  `security_manager/crypto.rs` contains MPL-2.0 burble code that its MIT/Apache
  SPDX hides, so we ship the MPL notice and that file's source.

## Phases

0. **Toolchain.** `firmware/` workspace, `thumbv7em-none-eabi` target in the
   flake, `nrfdfu` from source, udev rule (done), embassy git pins, `deny.toml`
   updates, mmz/outdatty scopes for the new crates. `just fix-check` green.
1. **MPSL gate.** Done 2026-09-11 — firmware at `0x1000` initializes MPSL and
   SDC, advertises (`b17c9a4e-…-b7e1`), enumerates as `4c4b:4253` HID keyboard,
   and typed over BLE from the desk CLI. Two requirements this cost: set
   `VTOR = 0x1000` and clear PRIMASK ourselves (`cortex-m-rt` does not relocate
   the vector table and this bootloader does not either, so every interrupt
   otherwise vectors through the MBR and MPSL init hangs), and use
   `SoftwareVbusDetect` (MPSL owns `POWER`, so `HardwareVbusDetect` never
   reports ready and the USB pull-up never rises). Issue alexmoon/nrf-sdc#103
   did not reproduce on this bootloader; the S140 fallback stays documented but
   unused.
2. **Protocol over the air.** `proto/` crate with codec + diff + layout, golden
   vectors, and a desk CLI that types into the dongle from the PC over BLE.
3. **Corrections.** Done 2026-09-12, except frame chunking. Hardware-verified:
   the bonded link (LESC Just Works via the SW1 window, bonded+encrypted
   writes, RNG seeded before advertising), bond persistence
   (`sequential-storage` over `nrf_mpsl::Flash` in `0xDE000..0xE0000`) across a
   power cycle and a DFU app update, the `0x04 Reset` session frame, snapshot
   corrections (`hello wrold` → `hello world` → `hel`), and the HID
   release-all on a mid-typing link cut with no stuck key. Open: frames longer
   than the ATT write limit need CLI chunking
   (`chunk-long-proto-frames-across-att-writes`).
4. **STT spike.** Probe app on the actual Honor: sherpa-onnx real-time factor and
   memory, Moonshine comparison, foreground-service behavior. Pick the default
   model from measurements, not specs. `android/` is a minimal Kotlin module
   built by AGP 9.4.0 (the dev shell lives in AGENTS.md).
   The streaming probe now runs the pinned zipformer transducer from a WAV or
   the mic and logs audio seconds, wall clock, RTF, partial-update latency and
   peak RSS per run under `BlustrokeProbe`; the assets come from `just
   android sherpa` / `just android models` into gitignored paths, with the model
   pushed to the device rather than bundled. Measured on the Honor (BMH-AN10,
   Android 10, arm64-v8a) with the 2023-06-26 chunk-16-left-64 int8 model over
   the 7.12 s sample, fed as fast as the engine consumes it: RTF 0.089–0.093
   (wall 0.63–0.66 s, ≈11× realtime), mean partial-update latency ~30 ms over
   18 updates, peak RSS ~320 MB (`VmHWM`), recognizer init ~3.2 s. The mic path
   paces at audio rate (RTF ≈ 1.0) and captured silence while the screen was
   locked, so its transcript was empty; the WAV path is the deterministic
   measurement.
   Moonshine Voice is the second engine, as its own application module
   (`android/moonshine/`, `com.blustroke.moonshine`) against
   `ai.moonshine:moonshine-voice:0.1.5` (MIT, Maven Central). It is a separate
   APK, not a product flavor, because both engines package a `libonnxruntime.so`;
   one module per engine sidesteps the duplicate-native-library clash without
   `pickFirsts`. The tiny streaming English set (nine quantized `.ort` files,
   ~74 MiB, `download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21`)
   is fetched by `just android moonshine-models` and pushed to the device. Over
   the same 7.12 s sample, fed as fast as it consumes it: RTF 0.435–0.451
   (≈2.2× realtime), mean partial-update latency ~190 ms over 14 updates, peak
   RSS 377–443 MB (`VmHWM`), transcriber init ~0.17 s. The mic path paced at
   audio rate (RTF 1.035) and the quiet room gave no speech, so its live
   partials are unconfirmed. Both engines mis-transcribe the synthetic espeak-ng
   sample (robotic TTS is out of domain): sherpa "BROWN FOX JUMPS OVER THE LANEY
   KNOG…", Moonshine "The quick round fox stumps over the lane…"; the timing
   numbers, not the words, are the measurement.

   | Engine | Model | RTF | Realtime | Partial | Peak RSS | Init | APK |
   | --- | --- | --- | --- | --- | --- | --- | --- |
   | sherpa-onnx | zipformer en 2023-06-26 int8 | 0.086–0.089 | ≈11.5× | 28.5–29.1 ms (n=18) | 318–319 MB | ≈3.0 s | 34 MB |
   | Moonshine Voice | tiny streaming q8 `.ort` | 0.435–0.451 | ≈2.2× | 187–194 ms (n=14) | 377–443 MB | ≈0.17 s | 23 MB |

   Decision: **sherpa-onnx is the default engine.** It is ~5× faster in real
   time, has ~6× lower partial latency and uses ~120 MB less peak RAM on the
   target Honor, where the foreground service shares the phone with the BLE
   link. Moonshine Voice stays behind the `SttEngine` seam for a fast-init,
   low-footprint option and for engines on phones that can afford it; it ships
   as its own APK and is not part of v1. Two consequences for the app: sherpa's
   ~3 s model init must happen off the main thread behind a visible "starting"
   state, and the bundled model is the measured 2023-06-26 int8. The second
   phone is ruled out for now — the Honor is the target.
5. **App.** Fork the sherpa-onnx sample, add service/toggle/settings/model manager,
   BLE central, pairing instructions. Sideload, no GMS. The `proto` Kotlin
   mirror is already in `android/proto`, tested against the Rust golden vectors
   by `just android test`. The BLE central landed: `android/app`'s `DongleLink`
   scans for the dongle's service, connects with autoConnect off, discovers the
   RX characteristic and writes frames in 20-byte ATT chunks behind a blocking
   `write(bytes)` seam; pairing follows the dongle's state characteristic
   instead of Android's bond. The foreground service and final screen remain.
   The service has landed: `DictationService` owns the mic and the recognizer
   with `foregroundServiceType="microphone"` and a Stop notification, loads the
   recognizer off the main thread, coalesces snapshots to about ten writes a
   second and releases the keys on stop, driven by the screen's Listen toggle
   through a process-local `DictationBus`. The in-app model manager has landed
   too: one tracked catalog pins each `[model <id>]` entry (size, mode,
   language, measured RTF/RSS) and its files, now stored per `models/<id>`,
   verified by sha256 and downloadable over HTTPS (progress, a `.part` rename
   after the hash, retry). The choice survives a restart, a deleted active
   entry falls back to the default, the old flat install migrates into it, and
   Listen waits for the active entry. The default is the 2023-06-26 int8
   transducer; the higher-accuracy option is its fp32 encoder. The screen is now
   a Compose shell: a four-destination bottom bar (Dictate/Sessions/Models/
   Settings) over one token file for dark/light/custom; the Dictate screen
   carries the status chip, Listen, New/Close session, Copy, the follow/jump
   transcript, the metrics sheet and the keycap toolbar; New restarts and Close
   ends the session without touching host text, and every Listen session is recorded
   to app-private storage for reopening and full re-diarization
   (docs/android-sessions.md); Models followed; Settings holds the key registry
   and the keybar editor offers every entry. Text commands followed: a Settings
   list of trigger phrases with ordered registry-key steps, matched over the
   trailing words as they arrive and played as `0x05` chords once the trigger
   has been backspaced — once per completed trigger (an extension fires, a
   revision does not), with the matcher, plan and store
   pure and JVM-tested. The command store then grew an optional global
   pre-word and post-word: a command that uses a side accepts the phrase
   `pre trigger post` and the whole phrase is removed before its steps play,
   each command opts out per side, and an empty word leaves matching exactly
   as before. Commands then joined the keybar: a labelled,
   secondary-tinted command keycap plays its steps directly, no trigger text
   typed and the dictation shadow untouched, kept as an `@command-N` reference
   that drops at load when its command is deleted. Settings itself became a
   list of sections (Devices, Pairing, Appearance, Keys, Commands, Logs, Debug,
   About) over a hand-rolled stack, so each subject owns its screen and devices
   have a home. The prototype's mark is now the app's identity: one geometry,
   drawn as a primary-tinted 28 dp brand row over the whole shell and a 64 dp
   logo on the pairing overlay, and wired as the adaptive launcher icon with a
   monochrome themed-icon layer. The proto chord check is now
   structural, so the app is the only gate; a custom key needs the reflashed
   dongle because the flashed image still rejects off-default usages. The
   release-readiness work is task-owned: pairing is
   `tasks/refactor-dongle-pairing-to-peripheral-initiated-security.typ`, user flashing moves off the repo in
   `tasks/ship-firmware-updates-without-the-repo.typ`, and host-side undo is
   `tasks/undo-the-last-phrase-on-the-host.typ`. The link handoff has landed:
   a process-scoped `DongleKeeper` owns the one GATT link, so Listen neither
   scans nor closes it and an idle chord shares the radio; a link-on never
   retypes a segment that began down; `tasks/refactor-dongle-pairing-to-peripheral-initiated-security.typ`
   carries the device verification.
6. **Later.** Beyond v1 (`carry-blustroke-beyond-english-and-one-pc`): the
   offline engine landed: any installed catalog entry can be the engine, and an
   offline family decodes silero-VAD windows through a serial queue, typing
   each when its decode returns. `moonshine-base-en-v2`,
   `sensevoice-zh-en-int8`, `whisper-small-multi-int8`,
   `whisper-base-multi-int8` and the focused `whisper-base-en-int8` ship; the
   multilingual entries take the device's first language as Whisper's hint.
   Devices landed: a device is a name, its host
   OS, an ordered host-layout cycle with its switch hotkey (a key or a modifier-only chord), and languages derived from the built-in layouts (`scripts/layouts.tsv` tags
   them) — the global pick wins when it covers what a device types, the
   best-covering entry otherwise, the catalog default when nothing covers it.
   Activating a model asks which device uses it; with none it creates a
   matching device, prefilled. The switch is refused without full coverage.
   Devices are pure user content; a fresh install uses the global pick and US
   English. A mixed-script utterance is typed as runs: the planner keeps the
   host's layout while it can type, then switches for the next run.
   A US-table run keeps the dongle-side snapshot diff, which heals after a drop; the rest is planned as key presses.
   The tables are generated: `just layouts` compiles a tracked list through
   nixpkgs libxkbcommon into `proto/src/main/resources/layouts.txt`, so us, ru,
   de, fr and es (AltGr levels included) ship from one generator that
   `scripts/layout-chords.tsv` and `layouts-check` hold honest. User tables
   landed beside them, built in Settings from a drawn keyboard and stored like
   devices; mixed-script runs landed with a per-device layout cycle and switch hotkey. The app UI localizes for the languages it
   recognizes: an English source locale, Russian and Simplified Chinese
   resource sets and a per-app language selector; the umbrella closes when
   adding a language or a layout is configuration plus `just layouts`. CJK
   stays recognition-only (Hanzi needs a host IME), and streaming languages
   landed earlier: a tracked `languages.txt` registry, per-model coverage
   with a code-switching flag, a focused Russian T-one CTC entry and a
   bilingual Chinese-English zipformer, both measured on the Honor.
   Windows/macOS layouts and more engines live inside those tasks; opt-in
   diarization landed (docs/android-diarization.md), its quality workstream
   under `tasks/improve-diarization-quality.typ`, live colors landed (84% window agreement at RTF 0.04), and the diarizer's runs now attribute
   every engine — token times where reported, per-run decodes otherwise — with concurrent runs labelled overlap/uncertain; the
   protocol-version handshake is closed (read-only `0x06` on `…b7e3`, old
   firmware warns instead of dropping Send). Protocol 2 widened the chord's
   modifier byte to all eight bits; 3 added `07` clear-bond, gated on the
   same read; 4 moved pairing to the dongle (`…b7e4` state, `…b7e5`
   control, `ARM`/`RESUME`), so the app no longer calls `createBond` or races
   SW1 with timing guesses.

## Standing risks

- MPSL + MBR (#103) — settled: the phase-1 failure was the missing VTOR
  relocation, not MPSL. The S140 fallback stays documented but unused.
- Raw `nrf_mpsl::Flash` is not cancel-safe; bonds go through a journaling layer
  and get a power-cut test.
- sherpa-onnx has no Maven artifact and churns between releases: pin 2.0.3 and
   vendor the AAR. Its real-time factor on the Honor is measured (RTF ≈0.09)
   and it is the default engine (phase 4).
- USB HID bus-reset does not notify the HID handler in embassy-usb 0.6.0; our
   typer resets its own protocol state on re-enumeration.
- Recognition is weak on non-native, accented English with the bundled small
   int8 model. The catalog ships the fp32 encoder (RTF 0.14, 548 MB peak RSS)
   and the offline engine (Whisper base.en: RTF 0.30, 497 MB peak RSS, draining
   a backlog behind the speech when slower); the synthetic A/B fixes a name the
   streaming int8 draft splits, but the accented A/B is still the maintainer's.
- Streaming models have a finite right context: a stream flushed with no
   trailing silence drops its last words (measured on T-one and the bilingual
   zh-en clip). The WAV probe is the worst case; the live mic usually has
   silence before its endpoint, and
   `recover-the-last-words-when-a-stream-finishes-without-silence` tracks a
   bounded silence tail on `finish()`.
- Non-US layouts are planned on the phone and sent as key presses, so a dropped
  link cannot heal like a US snapshot. The current segment now recovers: on
  reconnect the app backs out the strokes it believes landed and retypes just
  that segment, never earlier text, though a stroke that landed after a failed
  write can still be re-typed.
- The radio start once died silently on a shipped image and the cause was never
   isolated. Two host-side effects explain the same symptom and must be ruled
   out first: a connected phone stops the dongle advertising, and a stale host
   bond hides it from discovery (`just dongle forget`). The boot blip, the
   bounded seed wait (red after 12 s) and the `stage-blink` ladder remain for a
   genuine firmware stall, and five power cycles each came up after the fix.
