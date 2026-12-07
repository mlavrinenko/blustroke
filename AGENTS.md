# blustroke

Knowledge lives where it applies: the code carries its own commentary,
[CONTRIBUTING.md](CONTRIBUTING.md) holds conventions, [ROADMAP.md](ROADMAP.md)
the phases, pins and standing risks, [android/README.md](android/README.md) the
app, and [docs/firmware.md](docs/firmware.md) the dongle. This file is only what
an agent must know before touching anything — keep it short, and put durable
detail in the code or in `docs/`.

## Working rules

- Start with bare `just`: every recipe, `.just/` modules included, with a
  one-line description; `just --list <module>` drills into one. Root verbs are
  project-wide, the modules answer as subcommands, and any shell body over five
  lines lives in `scripts/` — the [Justfile](Justfile) header carries the
  recipe-writing rules.
- Drive the attached phone through `just device`, not hand-rolled adb;
  `just device ui` prints a tap point for every labelled node. Hold the screen
  on once per phone session — `just device stay-awake 30`, restored with
  `just device sleep-again` or automatically by `just device net-down` — and
  the hold spans every probe and tap until then. A locked phone is asked to
  unlock by the operation that needs it: `just device await-unlock` buzzes and
  waits for the human's fingerprint, and the input recipes and probes check
  and ask themselves, so the request never repeats inside one session. Run
  these yourself and never ask the user to run a command.
- Delegate in a worktree: `just fork <slug>` branches from main (`--base=@` for
  HEAD) as a sibling worktree, and `just land`, run there, gates it with
  `just check` and fast-forwards main. Never a bare `wt merge`, and the hooks
  live in [.config/wt.toml](.config/wt.toml).
- Every arm of `just check` is `just mmz <subgate>`, memoized on its declared
  inputs; a new arm needs its rule in [.mmz/config.yaml](.mmz/config.yaml).
  Never wrap an arm in `chronic`: a hit is quiet, a miss must stream.
- [outdatty.yaml](outdatty.yaml) couples sources to dependents: when a change
  drifts, update the dependents, run `just outdatty-update`, and commit the
  refreshed `outdatty.lock` with it. Add a group for a new coupled file.
- `just check-file-size` (linecop, limits in [.linecop.yaml](.linecop.yaml))
  and `just check-dry` (jscpd) enforce size and duplication: split along a
  seam or extract a shared helper, never shave to fit a limit.
- Kotlin follows the same "one linter" rule: `just android lint` is the gate,
  `just android fmt` fixes what ktlint reports, and `.editorconfig` and
  `detekt.yml` carry the deliberate exceptions.
- Every string a user sees lives in the app's `strings.xml` and is a gate:
  `just android labels-check` holds the English to the Vale rules and the
  plain-English standard behind them, and `just android labels` writes them
  all to `var/labels.md` for review. The conventions and the dropped rules
  are in [docs/ui-text.md](docs/ui-text.md).
- Protocol and platform claims cite the pinned official documents fetched by
  `just references` into `var/reference/`, indexed by
  [docs/references.md](docs/references.md) — not memory.
- `just deny` and `just outdated` need network and are not gates; run `deny`
  after touching dependencies. `just test` is the gate, through nextest;
  `just cover` then `just crap`, and a CRAP finding is fixed with tests or
  less branching, never a raised threshold.
- Tests: inline `#[cfg(test)]` units and `tests/it/` CLI tests (one binary), per
  [CONTRIBUTING.md](CONTRIBUTING.md); finish with `just fix-check` green.
- The dev shell carries the toolchain and loads itself when the `.envrc` is
  allowed, including in non-interactive shells — run project commands bare, not
  wrapped in `direnv exec .`. A missing tool means the `.envrc` is blocked: run
  `direnv allow`. It also resolves the state root to the primary checkout's
  `var/state`, so a worktree owns only build output: never put an AVD, a
  keystore, a cache or a fetched model inside one, and run `just doctor` when a
  device or a path looks wrong.
- A Nix build that starts compiling the world is a substituter problem until
  proven otherwise: never add or switch to a mirror to route around a slow or
  unreachable cache — a partial mirror turns a minutes-long substitute into
  hours of source builds. Retry the configured cache and report the delay
  rather than working around it.
- Review UI screenshots with the dev shell's Pillow — `python3` plus
  `PIL.Image` to open, crop and zoom the PNGs under `var/screens/` — not a
  host viewer.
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
  two cannot drift, and its mmz scope keeps an Android edit busting outdatty.
  App details: [android/README.md](android/README.md).

## Privacy

This repository is published. Never commit real speech recordings, their
transcripts, voice samples or device identifiers (ADB serials, Bluetooth
addresses, USB serials). Test audio is synthetic and generated by a recipe;
models and native libraries stay gitignored, fetched by pinned URL and hash.
`just privacy-check` and `just secrets-check` are `just check` arms (gitleaks is
local-only: no network, no telemetry). `just secrets-history` audits the whole
history out of band — before publishing, never per commit.

See [CONTRIBUTING.md](CONTRIBUTING.md) for conventions and code standards.
