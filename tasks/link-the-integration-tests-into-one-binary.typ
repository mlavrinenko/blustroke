#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Link the integration tests into one binary",
  priority: 5,
  tags: ("tests",),
  status: done(
    2026,
    10,
    11,
  )[one it test binary beside proto's golden; 50 tests as before],
)

== AS-IS

- Cargo builds one executable per file in `tests/`, and each links every dependency again. The root crate has two, `tests/cli.rs` and `tests/gates.rs`; `proto/tests/golden.rs` is the workspace member's only one.
- Measured 2026-10-11 in mindtape: 74 test files gave `target/debug/deps` 263 executables averaging 298 MB, 80 GB in all. `just cover` builds the whole set a second time, instrumented: 51 GB in one worktree, and the disk filled. canibump's 7 test files built 28 binaries of about 37 MB each.
- Debug info size is handled host-wide in `~/.nix` (task `shrink-rust-dev-builds-host-wide-with-line-table-debug-info-and-weekly-unit-cleanup`); this task is the per-repo half. Two files is a small saving today, but every new file under `tests/` would add a binary.


== TO-BE

- `tests/it/main.rs` declares `mod cli;` and `mod gates;`, so `cargo test --no-run` builds one integration binary for the root crate (the proto member keeps its single `golden` one).
- The test count equals the baseline, and nextest still runs each test in its own process, with names now under `it::`.
- Every doc, gate and path list that names `tests/cli.rs` or `tests/gates.rs` follows the move.


== Plan

+ Record the baseline: `cargo nextest list --workspace 2>/dev/null | grep -c '^    '`, and after `cargo test --no-run` the count from `find target/debug/deps -maxdepth 1 -type f -executable | wc -l`.
+ Move `tests/cli.rs` and `tests/gates.rs` to `tests/it/` with `git mv`, and add `tests/it/main.rs` with one `mod <file>;` per moved file. Cargo autodiscovers `tests/it/main.rs` as the test target `it`. Check: `cargo test --no-run` compiles.
+ Fix relative paths. `include_str!`, `include_bytes!` and `#[path]` are relative to the source file; `env!("CARGO_MANIFEST_DIR")` paths, which `tests/gates.rs` uses for `scripts/*.sh`, are unaffected. Neither file declares `mod common` today; if a shared helper appears, put it in `tests/it/common/mod.rs`, declared once in `main.rs`.
+ `Cargo.toml` has no `[[test]]` entries; add one only if autodiscovery fails.
+ Update what names the old files. Find them with `grep -rn "tests/" --exclude-dir=target --exclude-dir=.git .`. Today's real hits are `CONTRIBUTING.md:45-47` (cites `tests/cli.rs`), `AGENTS.md:45`, `scripts/crap.sh:14,30` and `.mmz/config.yaml:34` (both use `tests/**`, which still matches), the `jscpd` line in `Justfile:190` (lists `tests`, still fine), and `outdatty.yaml:88` plus `outdatty.lock:404` (name `proto/tests/golden.rs`, which stays). Run `just outdatty-update` only if a coupled path changed.
+ Check: the nextest count equals step 1, `cargo test --no-run` shows one integration executable for the root crate, and `just fix-check` and `just check` are green.


== Acceptance

- `cargo nextest list --workspace` lists the same number of tests as before the move.
- `cargo test --no-run` builds exactly one integration executable for the root crate (`it`), beside proto's `golden`.
- `just fix-check` is green, and no file in the repo still names `tests/cli.rs` or `tests/gates.rs`.


== Invariants

- Inline `#[cfg(test)]` unit tests keep their place; they already share one binary per crate.
- What each test asserts stays byte-identical; only the module path in its name changes.


== Non-goals

- Debug info settings, which are host-wide.
- Merging `proto/tests/golden.rs`: it is already the member's only integration binary.


== Files

- tests/cli.rs, tests/gates.rs (move to tests/it/), tests/it/main.rs (new)
- CONTRIBUTING.md, AGENTS.md (path mentions)


== Risks

- Per-file `#![...]` inner attributes and top-level `use` collisions surface when the files become modules of one crate; fix each in its file.
- A filter or override that names `binary(cli)` breaks silently, so grep for `binary(` as well as `tests/`.

