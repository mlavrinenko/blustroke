#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Make crap, deny and mmz report their verdict",
  priority: 4,
  tags: ("tooling", "ci"),
  status: done(2026, 9, 13)[verdict-only gates; just check green],
)

== AS-IS

`just crap` scores every function with `--threshold 30` and no `--min`, so a
green run prints thousands of rows and grades test helpers at 0% covered; a
stale lcov from an earlier cover run is used without a word. `just deny`
prints cargo-deny's inclusion graph around a one-line verdict on both crates.
On a miss, `just mmz <gate>` lets just print its own `error: Recipe 'mmz'
failed` line under the real failure.


== TO-BE

Every gate prints its verdict and only the rows that justify it; a red run
still names every offender. `just crap` refuses an lcov older than the
sources, and `just mmz` is silent, like mindtape's.


== Plan

+ `just crap`: `--min 30` matched to `--threshold 30`; exclude `tests/**`,
  `proto/tests/**` and `**/*_tests.rs`.
+ add an `_lcov-stale-reason` recipe over `src tests proto` (`find -newer`)
  and refuse before scoring when the lcov predates it.
+ `just deny`: `--hide-inclusion-graph` on both root and firmware.
+ `[no-exit-message]` on `mmz *ARGS`.
+ measure each before/after, update CHANGELOG, run `just cover && just crap`,
  `just deny`, `just check`.


== Acceptance

+ a green `just crap` prints a handful of rows; the red case still lists its
  offenders.
+ `just crap` on an lcov older than the last source edit fails with the
  reason.
+ `just deny` prints the verdict with no inclusion graph.
+ `just check` is green.


== Non-goals

- none

== Files

- Justfile, CHANGELOG.md


== Outcome

- Commit 24bdf56. `just crap` refuses a stale lcov via `_lcov-stale-reason`,
  excludes test code, and prints only rows at or above `--min 30`; `just deny`
  hides the inclusion graph on both workspaces; `mmz` carries
  `[no-exit-message]`.
- Measured: `just crap` 191 -> 12 lines green; touching `src/lib.rs` makes it
  refuse with `lcov predates src/lib.rs` and exit 1; `just deny` 693 -> 92
  lines; `just check` green.


== Risks

- none
