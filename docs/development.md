# Developing blustroke

How to set up, build, test and flash blustroke. [CONTRIBUTING.md](../CONTRIBUTING.md)
holds the conventions every change must follow, and
[firmware.md](firmware.md) covers the dongle's board, memory map and security
model. The Android assets, app and probes are detailed in
[android/README.md](../android/README.md).

## Dev shell

The toolchain lives in the Nix flake:

```bash
direnv allow         # or: nix develop
just install-hooks   # pre-commit hook running the memoized gate
```

Run the recipes inside that shell. An allowed `.envrc` loads it for
non-interactive commands too, so call recipes bare; a missing tool means the
`.envrc` is blocked — run `direnv allow`. A bare `just` lists them. `adb` is on
the default shell's PATH for inspecting an attached device (`adb logcat`, `am
force-stop`), and so do the JDK, Gradle and the Android SDK — one shell for
both Rust and Android work.

The recipes are organised as a facade: the root `Justfile` keeps the public
names and delegates to `.just/` by domain, and any body longer than a few
lines lives in `scripts/`. Every recipe carries a `[doc("...")]` attribute, so
bare `just` reads as an index; commentary that is not the one-line description
sits above the attribute as a comment. The grouped view is there when it
helps, e.g. `just android build` or `just device ui`.

## State

Everything that costs more than a minute to recreate lives in the primary
checkout's gitignored `var/state`, never in a worktree — `just land` removes a
worktree, and an AVD, a keystore or a 2.7 GB NDK cache must not go with it:

| Path | Holds |
| --- | --- |
| `gradle/` | `GRADLE_USER_HOME`: the distribution and dependency cache |
| `android/` | `ANDROID_USER_HOME`: the debug keystore and the AVDs |
| `models/` | catalog files, keyed by their pinned sha256 |
| `cache/` | the NDK, the sherpa tarball and its checkout |

`git rev-parse --path-format=absolute --git-common-dir` resolves to the
primary's `.git` from any worktree, so its parent is the one directory that
outlives them all; build output is the only thing a worktree owns. `just
doctor` asserts it, and `just fork` runs it as a `pre-start` hook. `just
android avd` creates the emulator's AVD there and prints its boot command, and
`scripts/android-device.sh` resolves the device once — `ANDROID_SERIAL` when
set, else the single attached one, else a failure that lists them.

## Build, test and gate

```bash
just check           # fmt, clippy, tests, unused deps, size, scope globs, drift, copy-paste, privacy
just test            # the workspace suite via nextest; green prints only its summary
just fmt             # format Rust, Kotlin and the Justfile
just fix-check       # clippy autofix, fmt, then `just check`
just cover           # coverage via cargo-llvm-cov, on the same nextest runner
just crap            # the CRAP gate; needs a fresh lcov from `just cover`
just deny            # cargo-deny: advisories, licenses, bans (needs network)
```

`firmware/` is its own cargo workspace for `thumbv7em-none-eabi`, so root
`cargo --workspace` does not build it: use `just fw build` or
`just fw release`, never root cargo against the manifest. The Android
project's JDK, Gradle and SDK live in the same default shell, so the
`just android-*` recipes run bare. After editing a file that outdatty couples,
run `just outdatty-update` before `just check`. Flashing and diagnosing the dongle
is [firmware.md](firmware.md): the `just fw flash` recipe is the maintainer path,
while a released image is verified against its published sha256 and flashed
with `nrfdfu` on a machine with no clone or Nix.

## Worktrees

Delegated work runs in a sibling worktree, made and landed by
[worktrunk](https://worktrunk.dev), which the dev shell carries:

```bash
just fork speaker-labels            # a sibling worktree, branched from main
just fork speaker-labels --base=@   # branch from this checkout's HEAD instead
just land                           # in the worktree: gate, fast-forward main, remove it
```

`.config/wt.toml` holds the hooks, so a clone needs only nix and direnv. A new
worktree gets its `.envrc` allowed and the primary checkout's debug keystore
linked in: the dev shell keeps `ANDROID_USER_HOME` inside each checkout, so
without the link every worktree mints its own signing key, and an APK signed by
a key the phone has never seen trips Huawei's AppGuard and then fails the
install with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. `just land` runs `just check`
first (a gate that already passed in the worktree is a memoized no-op), refuses
a dirty tree, and fast-forwards after rebasing onto main. Removing the worktree
stops its Gradle daemon, then imports its mmz records into the primary checkout,
which still judges each against its own tree.

## Android assets

The app builds against pinned assets that are never committed; fetch them once:

```bash
just android sherpa         # sherpa-onnx .so files and the vendored Kotlin API
just android models         # the default catalog entry, fetched by pinned hash
just android samples        # the WAV probe fixtures, synthesized by scripts/say.sh
just android build          # assemble one APK with sherpa-onnx and TinyASR
just android tinyasr-probe  # compare streaming engines on a read-only AVD
just android install        # build and push it over adb (wakes the phone first)
just android screens        # headless AVD screenshots; `screens-readme` refreshes docs/screens/
```

`just android model <id>` fetches any other catalog entry (`all` for every one),
`just android push-models` copies the fetched models to the app's external files
dir, and `just android test` runs the Kotlin codec and app JVM tests. The catalog
is one tracked list the recipes and the in-app download share. `just android
samples` synthesizes one clean clip per wave-1 language through an OpenAI-compatible TTS
endpoint (`$TTS_URL`, default `http://localhost:8086`; `$TTS_MODEL`/`$TTS_VOICE`
override the model and voice) and keeps files that already exist, so the
fixtures are generated, never committed. Copy `.env.example` to `.env`
(gitignored, loaded by `.envrc`) to set the endpoint per machine; an exported
variable wins over the file. The probes
(`just android probe`, `just android moonshine-*`) and the asset details are in
[android/README.md](../android/README.md).

## Host CLI

`blustroke` speaks the same protocol from a desktop, for testing without the
phone:

```bash
blustroke type "hello" --dry-run   # print the encoded frames; no radio
blustroke type "hello"             # find the dongle and type it
blustroke type "hello wrold" "hello world" "hel"   # corrections in one session
blustroke chord ralt q             # one chord: right Alt + Q
blustroke chord gui space          # Super+Space
blustroke chord alt,shift none     # Alt+Shift, a modifier-only hotkey
blustroke chord ralt q --dry-run   # print the encoded frame; no radio
```

Because the dongle diffs snapshots, only the changed tail is retyped. The CLI is
a developer tool, not part of the phone-to-dongle path.

`chord` sends one key press with modifiers — the same frame the phone sends for
a planned stroke — so keys that need `AltGr` (right Alt) or a desktop shortcut
that needs Gui can be checked on a real host with no phone in the loop. The
modifier list combines names (`ctrl`, `shift`, `alt`, `gui`, plus the right-hand
`rctrl`, `rshift`, `ralt`/`altgr`, `rgui`; `super`/`lgui` for Gui; or `none`).
The key is a US letter or digit (a physical position, so it names the same key
under any host layout), a named key (`enter`, `space`, `tab`, `esc`,
`backspace`, `caps`, `home`, `end`, `pageup`, `pagedown`, `delete`, the arrows),
`none` for a modifier-only chord such as Alt+Shift, or a raw HID usage in hex.
Focus a text field to check what it types, or watch
the kernel events (`evtest`, or `xev` under X11) to see the exact usage.

The repeatable version of that check is `just dongle chord-check`: it grabs the
dongle's keyboard node, sends right-Alt+Q and Gui+Space, and fails unless the
events arrive. It needs this host bonded to the dongle — `just dongle bond`
does that (hold SW1; it evicts the phone's bond, so re-pair the phone after) —
and the dongle free, since a connected phone stops it advertising.

## The device on the desk

`just device` drives the attached phone without opening the app first:
`click X Y` taps, `long-press X Y` holds past Compose's timeout, and `text`,
`key`, `swipe` and `screenshot NAME` cover the rest. `ui` dumps the hierarchy
and prints the tap point of every labelled node — clickable ones marked `tap` —
so a click is copy-paste from its output; `find TEXT` filters it, `tap-text`
and `long-press-text` act on a node, `wait-text` polls until one appears, and
`fill TEXT CONTENT` taps the editable match and types into it. `just device
fixtures` seeds the tracked device book. `stay-awake MINUTES` holds the screen
on for a tap run and `sleep-again` restores the timeout it replaced;
`await-unlock` buzzes the phone and waits when the keyguard is up, and the
probe scripts (which drive the phone for minutes) hold and restore the timeout
and wait for an unlock themselves.

## Layout data

`just layouts` generates `android/proto/src/main/resources/layouts.txt` from
`scripts/layouts.tsv`: for each listed layout it compiles the keymap with
nixpkgs libxkbcommon and, in process, walks every key the position table names
and every shift level that key reaches (`xkb_keymap_key_get_syms_by_level` and
`xkb_keymap_key_get_mods_for_level`), writing the reverse map — code point to
HID scancode and modifier byte. Adding a layout is a row in the list, never a
Kotlin table. `scripts/layout-positions.tsv` is the one hand-made table: a HID
usage is a physical position, not an evdev keycode minus eight (AD01 is 0x14,
AC01 is 0x04), so every name is spelled out once. `just check`'s
`layouts-check` arm regenerates and fails when the committed asset drifts.

The Kotlin codec owns that asset: `android/proto` carries `layouts.txt` as a
classpath resource, and `UsEnglish` and the app's `LayoutCatalog` both read it
through `Layouts`, so the generated `us` section is what the golden-vector
`key`/`unknown`/`diff` records pin against the Rust table the firmware compiles
in. A hand Kotlin table would be a third copy that could drift.

`scripts/layout-chords.tsv` is the corpus the generator checks on every run:
one HID chord per row and the text it must compose under a named XKB layout,
over `us`, `ru`, `de`, `fr` and `es` with their AltGr level-3 characters. A
corpus row the generated asset contradicts fails the generator rather than
shipping. Dead-key compose is not walked, so every row is one chord's direct
level output.

