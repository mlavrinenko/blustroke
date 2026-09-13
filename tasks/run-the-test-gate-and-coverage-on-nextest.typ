#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Run the test gate and coverage on nextest",
  priority: 3,
  tags: ("tooling", "ci"),
  status: done(
    2026,
    9,
    13,
  )[nextest gate live; just check green; cover on the same runner],
)

== AS-IS

`just test` runs `cargo test --workspace`: 93 lines for 43 tests, and a
filtered run still prints a result block for every binary that matched
nothing. `just nextest` exists as a dev aid on the default profile (49 lines,
one PASS per test). `just cover` instruments the same cargo-test model, and
`just count-tests` greps `test result:` out of `cargo test`, so it would
report `0 tests` the moment the runner moves. CI reaches the gate through
`just check` -> `mmz just test`.


== TO-BE

nextest is the gate: a green run is a handful of lines, a red one prints the
failure in full. `just test` and `just cover` share one execution model, the
output level lives in `.config/nextest.toml` because `cargo llvm-cov nextest`
ignores `--status-level`, and the count comes from `nextest list`. No doctest
pass: the repo has none, and that decision is recorded.


== Plan

+ add `.config/nextest.toml` with `[profile.default] status-level = "fail"`,
  list it in `.mmz/config.yaml` gates-meta and `outdatty.yaml` dev-docs
  sources, refresh the lock.
+ `just test` -> `cargo nextest run --workspace --status-level fail "$@"`
  with `[positional-arguments]`; drop the `just nextest` recipe.
+ `just cover` -> `cargo llvm-cov clean --workspace`, then
  `cargo llvm-cov nextest --workspace --no-report`; reports unchanged.
+ `just count-tests` -> `cargo nextest list --message-format json | jq`;
  add `jq` to the dev shell.
+ update AGENTS.md, CONTRIBUTING.md, docs/development.md, the flake comment
  and CHANGELOG.
+ `just outdatty-update`, `just check`, and measure both runners.


== Acceptance

+ `just test` green prints fewer than ten lines; a red suite still prints the
  failure and exits non-zero.
+ `just cover` and `just crap` are green from one `cargo llvm-cov nextest` run.
+ `just count-tests` prints the real number (43 today).
+ `just check` is green; `outdatty check` is green after the docs edits.
+ no `just nextest` recipe remains and no doc points at one.


== Non-goals

- a doctest pass: the tree has no doctests, so there is nothing to gate.


== Files

- Justfile, flake.nix, .config/nextest.toml, .mmz/config.yaml, outdatty.yaml,
  AGENTS.md, CONTRIBUTING.md, docs/development.md, CHANGELOG.md


== Risks

- `cargo llvm-cov nextest` accepts and ignores `--status-level fail`; the
  profile file is the only place both runners read it.


== Outcome

- Commit a882b59. `just test` is `cargo nextest run --workspace --status-level
  fail "$@"`; the level lives in `.config/nextest.toml`; `just nextest` is
  gone; `just cover` cleans, then runs `cargo llvm-cov nextest` on the same
  runner.
- Measured: `just test` 93 -> 6 lines at 43 tests; a scratch failing test
  printed its assertion and exited 100; `just cover` 26 lines green at 82.43%
  lines against the 70% floor; `just count-tests` prints `43 tests`.
- `just check` green (12 arms). The new file is a gates-meta input and a
  dev-docs source, so an edit re-runs the gates and busts outdatty.

