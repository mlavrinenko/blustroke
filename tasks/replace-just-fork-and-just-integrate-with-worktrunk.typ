#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Replace just fork and just integrate with worktrunk",
  priority: 5,
  tags: ("tooling",),
  status: proposed(2026, 10, 11),
)

== AS-IS

- `just fork <slug> [base]` runs `scripts/fork.sh` and `just integrate <branch>` runs `scripts/integrate.sh`, 213 lines of bash copied from mindtape on 2026-10-10.
- mindtape and canibump moved to worktrunk, with the hooks in the repo (`.config/wt.toml`, `worktrunk` in the dev shell), so a fresh clone needs only nix and direnv. This copy is a second one that drifts.
- The dev shell has no `wt`, and its mmz is 0.10.0, which has no `mmz --import`.


== TO-BE

- `worktrunk` is in the dev shell and `.config/wt.toml` holds the hooks: `pre-start` runs `direnv allow`, `pre-merge` runs `just check`, `pre-remove` runs `mmz --import` into the primary checkout.
- `just fork <slug> [wt switch flags]` wraps `wt switch --create --yes`, and `just land [wt merge flags]` wraps `wt merge --no-squash --no-commit --yes`.
- `scripts/fork.sh` and `scripts/integrate.sh` are gone, and nothing names them or `just integrate`.


== Plan

+ Read both scripts and map each behaviour to a hook, or drop it with a reason.
+ Add `worktrunk` to `flake.nix`; `nix flake update mmz` for `mmz --import` (mmz >= 0.12.0).
+ Write `.config/wt.toml`; replace the two recipes with `fork` and `land`; delete the scripts.
+ Update `.mmz/config.yaml`, `outdatty.yaml`, `AGENTS.md` and `CONTRIBUTING.md`, then `just outdatty-update`.
+ Dogfood: `just fork scratch --base=@`, a trivial commit, `wt hook pre-merge --yes --var target=main`, `wt remove scratch -D --yes`.
+ Run `just fix-check`.


== Acceptance

- `just fork scratch --base=@` creates `../blustroke.scratch` with its `.envrc` allowed, and `wt hook pre-merge --yes --var target=main` there runs `just check`.
- `wt remove scratch -D --yes` prints `mmz: imported N records`, and main is unchanged.
- `grep -rn "integrate.sh\|fork.sh\|just integrate" --exclude-dir=.git --exclude-dir=target .` finds nothing outside `tasks/` history.
- `just fix-check` is green.


== Non-goals

- none

== Files

- flake.nix, flake.lock, .config/wt.toml (new), Justfile, scripts/fork.sh and scripts/integrate.sh (deleted)
- AGENTS.md, CONTRIBUTING.md, outdatty.yaml, outdatty.lock


== Risks

- Hooks run in the worktree being removed, so `mmz --import` must `cd` into the primary checkout first.
- `mt check --commits` is not a hook here: `.mindtape/config.toml` has `[commits] rules = []`.

