#!/usr/bin/env bash
# scripts/integrate.sh — the body of `just integrate`, copied from mindtape's
# recipe and the inverse of fork.sh.
#
# A fast-forward writes no commit, so the pre-commit hook never fires on the
# merge: without this assertion "the gate ran at integration" means whatever
# the integrator typed. The assertion is read from the worktree, not from this
# checkout — mmz's cache records are per-tree, so "did the gate pass against
# the code being merged" can only be answered where that code is. It must be
# asked before main moves and before the worktree is gone.
#
# It never runs the gate; a slow command at merge time is how a bypass gets
# invented. There is no waiver: `git merge --ff-only` by hand is the deliberate
# escape hatch, and it does not read as blessed.
set -eo pipefail

branch="$1"

# `git worktree list --porcelain` is the only mapping from a branch to its
# directory. A branch checked out nowhere carries no gate record to read.
wt=$(git worktree list --porcelain | awk -v ref="refs/heads/$branch" '
    /^worktree / { path = substr($0, 10) }
    /^branch /   { if (substr($0, 8) == ref) { print path; exit } }
')
if [ -z "$wt" ]; then
    echo "integrate: no worktree has '$branch' checked out" >&2
    echo "  a branch with no worktree carries no gate record; \`just fork $branch\` stands one up" >&2
    exit 1
fi

here=$(git rev-parse --show-toplevel)
onto=$(git symbolic-ref --short HEAD 2>/dev/null || echo "detached HEAD")
if [ "$wt" = "$here" ]; then
    echo "integrate: this checkout IS the worktree holding '$branch'" >&2
    echo "  run it from the checkout holding the branch you are merging INTO" >&2
    exit 1
fi

# Asked before the merge, though `git worktree remove` would refuse anyway: it
# would refuse at the end, after this checkout has already moved.
dirty=$(git -C "$wt" status --porcelain)
if [ -n "$dirty" ]; then
    echo "integrate: $wt has uncommitted changes:" >&2
    sed 's/^/  /' <<<"$dirty" >&2
    echo "  commit them there (which re-runs the gate), or discard them, then integrate again" >&2
    exit 1
fi

# Checked before the gate so a branch that cannot land never spends a gate
# assertion arguing about it. Rebasing is out of scope: a conflict is a
# person's job.
branch_sha=$(git rev-parse --verify "refs/heads/$branch")
head_sha=$(git rev-parse --verify HEAD)
if ! git merge-base --is-ancestor "$head_sha" "$branch_sha"; then
    echo "integrate: '$branch' is not a fast-forward of $onto" >&2
    echo "  HEAD $head_sha  branch $branch_sha — rebase the branch onto this checkout first" >&2
    exit 1
fi

# `cd` rather than only `direnv exec "$wt"`: direnv exec loads that directory's
# environment but does not change the working directory, and mmz resolves its
# manifest from cwd upward — without the cd it would answer about this
# checkout's cache instead of the one being merged. The direnv hop is what puts
# mmz and every gate tool on PATH; fork.sh `direnv allow`s the worktree. Falling
# back to a bare command is right rather than fatal for a worktree made some
# other way.
run_in_worktree() {
    if command -v direnv >/dev/null 2>&1; then
        (cd "$wt" && direnv exec . "$@")
    else
        (cd "$wt" && "$@")
    fi
}

# The verdict is `--is-fresh`'s own exit code, and mmz names each stale or
# failed arm before exiting. The exit code separates a stale or failed rule (1)
# from a selection holding no rule at all (7), which mmz reports with no output
# of its own; a branch that checked nothing must be refused.
gate=0
run_in_worktree mmz --is-fresh --tag gate || gate=$?
if [ "$gate" -ne 0 ]; then
    if [ "$gate" -eq 7 ]; then
        echo "integrate: $wt: mmz found no gate-tagged rule — that branch's .mmz/config.yaml declares none" >&2
    else
        echo "integrate: $wt: the arms above are not fresh, so the gate has not passed against '$branch'" >&2
    fi
    echo "  re-run \`just check\` in $wt, then integrate again" >&2
    exit 1
fi

git merge --ff-only -q "$branch"
git worktree remove "$wt"
echo "integrate: $wt: gate fresh; $onto fast-forwarded to $(git rev-parse --short HEAD), worktree removed"
