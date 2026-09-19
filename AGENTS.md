# blustroke

Knowledge lives where it applies: the code carries its own commentary,
[CONTRIBUTING.md](CONTRIBUTING.md) holds conventions, [ROADMAP.md](ROADMAP.md)
the phases, pins and standing risks, [android/README.md](android/README.md) the
app, and [docs/firmware.md](docs/firmware.md) the dongle. This file is only what
an agent must know before touching anything — keep it short, and put durable
detail in the code or in `docs/`.

## Working rules

- Use the [Justfile](Justfile) for repeatable operations: the root holds the
  project-wide verbs, the domain recipes live in `.just/` and answer as
  subcommands (`just android build`, `just dongle scan`, `just fw flash`,
  `just device click`), and any body over five lines lives in `scripts/`.
  Bare `just` lists every recipe, module recipes included — run it when you
  need a verb you have not used; `just --list <module>` drills into one.
  `set shell` gives every recipe line `bash -eo pipefail`; just runs each line
  in a fresh shell, so a script, not a recipe shebang, is where one shell must
  span lines.
- Drive the attached phone through `just device`, not hand-rolled adb:
  `click X Y`, `long-press`, `swipe`, `text`, `key`, `screenshot`, and the
  label verbs `ui`/`find`/`tap-text`/`long-press-text`/`wait-text`/`fill`.
  `just device ui` prints the tap point of every labelled node, so a click is
  copy-paste from its output.
- Every arm of `just check` is `just mmz <subgate>`, memoized on its declared
  inputs. A new arm needs its rule in [.mmz/config.yaml](.mmz/config.yaml) — an
  unmatched command is a hard error, never a silent skip. Never wrap an arm in
  `chronic`: a hit is quiet, a miss must stream.
- [outdatty.yaml](outdatty.yaml) couples sources to dependents. When `just check`
  reports drift, update the dependents, run `just outdatty-update`, and commit
  the refreshed `outdatty.lock` with the change. Add a group for any new coupled
  file.
- `just check-file-size` (linecop): Rust 500 lines, Markdown 200, with a recorded
  300-line override for the living docs in [.linecop.yaml](.linecop.yaml). Split
  a module along its seams; never shave.
- `just check-dry` (jscpd): duplicated Rust of 70 tokens or more. Extract a
  shared helper.
- Kotlin follows the same "one linter" rule: `just android lint` (ktlint and
  detekt, from the default shell, so CI runs it) is a `just check` arm and
  `just android fmt` fixes what ktlint reports; `.editorconfig` and `detekt.yml`
  carry the deliberate exceptions. `just android compile` is the second Kotlin
  arm — the Gradle compile with `allWarningsAsErrors`, from the default shell,
  which carries the SDK — so a warning fails `just check` and every
  `just android build`; `just android check` runs both by hand.
- Protocol and platform claims cite the pinned official documents fetched by
  `just references` into `var/reference/`, indexed by
  [docs/references.md](docs/references.md) — not memory.
- `just deny` (advisories, licences, bans) and `just outdated` need network and
  are not gates; run `deny` after touching dependencies. `just test` is the
  gate and runs through nextest; `just cover` instruments the same runner, and
  both read one output level from `.config/nextest.toml`. `just cover` then
  `just crap`: fix a CRAP finding with tests or less branching, never a raised
  threshold.
- Tests: inline `#[cfg(test)]` units; CLI/integration in `tests/` with
  `assert_cmd` + `predicates`. Finish with `just fix-check` green; it ejects
  oversized inline tests.
- The dev shell carries the toolchain and loads itself when the `.envrc` is
  allowed, including in non-interactive shells — run project commands bare, not
  wrapped in `direnv exec .`. A missing tool means the `.envrc` is blocked: run
  `direnv allow`.
- A Nix build that starts compiling the world is a substituter problem until
  proven otherwise: never add or switch to a mirror to route around a slow or
  unreachable cache — a partial mirror turns a minutes-long substitute into
  hours of source builds. Retry the configured cache and report the delay
  rather than working around it.
- Review UI screenshots with the dev shell's Pillow — `python3` plus
  `PIL.Image` to open, crop and zoom the PNGs `just android screens` and
  `adb exec-out screencap` write under `var/screens/` — not a host viewer.
- Filter noisy command output with `chronic` or `grep`.

## Workspaces

- Root: the host CLI and the `proto` crate, which holds the wire protocol, the
  diff engine and the golden vectors the app also reads. `www/` is a placeholder.
- `firmware/` is a separate `no_std` workspace for `thumbv7em-none-eabi`; root
  `cargo --workspace` deliberately does not build it. Build, flash and diagnose
  only through `just fw build` / `just fw release` / `just fw flash`, never
  root cargo against the manifest: cargo resolves `.cargo/config.toml` from the
  working directory, so the cross build loses its linker script. The board map,
  memory layout, bond store, boot indicators and the security model live in
  [docs/firmware.md](docs/firmware.md) and in the code.
- `android/` is a separate Gradle project, not a workspace member. `:proto`
  mirrors the Rust codec against the same `proto/testdata/vectors.txt`, so the
  two cannot drift; `just android test` runs the JVM tests. `just check` lints
  and compiles the Kotlin (the compile is one of its arms);
  `just android check` runs both by hand, and modules compile with warnings as
  errors. Its mmz scope also keeps an Android edit busting outdatty. App
  details: [android/README.md](android/README.md).

## Privacy

This repository is published. Never commit real speech recordings, their
transcripts, voice samples or device identifiers (ADB serials, Bluetooth
addresses, USB serials). Test audio is synthetic and generated by a recipe;
models and native libraries stay gitignored, fetched by pinned URL and hash.
`just privacy-check` and `just secrets-check` are `just check` arms (gitleaks is
local-only: no network, no telemetry). `just secrets-history` audits the whole
history out of band — before publishing, never per commit.

See [CONTRIBUTING.md](CONTRIBUTING.md) for conventions and code standards.
