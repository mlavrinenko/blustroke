#!/usr/bin/env bash
# scripts/fork.sh — the body of `just fork`, copied from mindtape's recipe.
#
# Stand up a worktree for a delegated agent: `git worktree add` on a new branch
# off a base resolved to a full sha up front, then `direnv allow` so the
# worktree's dev shell loads before the agent's first gate run pays for it.
# The read-back at the end is the load-bearing part: a worktree branched off
# the wrong base ships a diff that passes its own gate while dropping whatever
# the real base carried. It can prove the worktree landed on the named commit;
# it cannot prove the named commit was the intended one, so it prints the
# assertion for the agent's prompt.
#
# Siblings, never children: the worktree lands beside the main checkout, so no
# path-walking tool sees a second tasks/ or android/ tree. Nothing is warmed —
# a cold `.mmz/cache/` is the honest state of a tree no gate arm has run in.
set -eo pipefail

slug="$1"
base="${2:-HEAD}"

if [[ ! "$slug" =~ ^[a-z0-9][a-z0-9-]*$ ]]; then
    echo "fork: slug '$slug' must match [a-z0-9][a-z0-9-]*" >&2
    exit 1
fi

main_root=$(dirname "$(git rev-parse --path-format=absolute --git-common-dir)")
fork_root="${BLUSTROKE_FORK_ROOT:-$(dirname "$main_root")}"
path="$fork_root/$(basename "$main_root")-$slug"

if ! base_sha=$(git rev-parse --verify --quiet "$base^{commit}"); then
    echo "fork: base '$base' does not resolve to a commit" >&2
    exit 1
fi
head_sha=$(git rev-parse --verify HEAD)

# `git worktree add` copies commits, never the working tree, so forking off a
# dirty HEAD hands the agent a base missing exactly the changes the caller is
# looking at. Only when the base resolves to HEAD: a named base says the
# working tree is not the subject. Untracked files count; `.gitignore` already
# keeps build trees out of this check.
if [ "$base_sha" = "$head_sha" ] && [ -z "$BLUSTROKE_FORK_DIRTY_OK" ]; then
    dirty=$(git status --porcelain)
    if [ -n "$dirty" ]; then
        echo "fork: HEAD is dirty — the fork would silently drop these changes:" >&2
        sed 's/^/  /' <<<"$dirty" >&2
        echo "  commit them, or name an explicit base, or set BLUSTROKE_FORK_DIRTY_OK=1" >&2
        exit 1
    fi
fi

# Reported, never refused: a named base behind or diverged from HEAD is a
# decision, but it is said out loud rather than noticed at integration.
if git merge-base --is-ancestor "$base_sha" "$head_sha"; then
    behind=$(git rev-list --count "$base_sha..$head_sha")
    if [ "$behind" -gt 0 ]; then
        echo "fork: base is $behind commit(s) behind this checkout's HEAD" >&2
        echo "  base $base_sha  HEAD $head_sha — the fork will not carry those commits" >&2
    fi
else
    echo "fork: base is NOT an ancestor of this checkout's HEAD" >&2
    echo "  base $base_sha  HEAD $head_sha — the fork starts on a divergent line" >&2
fi

git worktree add -b "$slug" "$path" "$base_sha"

wt_head=$(git -C "$path" rev-parse HEAD)
if [ "$wt_head" != "$base_sha" ]; then
    echo "fork: the new worktree is not at the base it was created from" >&2
    echo "  requested $base_sha  worktree HEAD $wt_head" >&2
    echo "  left in place for inspection — remove it with \`git worktree remove $path\`" >&2
    exit 1
fi
wt_branch=$(git -C "$path" symbolic-ref --short HEAD)
if [ "$wt_branch" != "$slug" ]; then
    echo "fork: the new worktree is on '$wt_branch', not '$slug'" >&2
    exit 1
fi

# Without this the worktree's `.envrc` is unauthorised, every gate tool comes
# from the dev shell, and the failure reads as a missing binary. The first load
# pays the flake evaluation, paid here rather than inside the agent's first
# gate run.
if command -v direnv >/dev/null 2>&1; then
    direnv allow "$path"
    echo "fork: loading the worktree's dev shell (first evaluation, once per worktree)" >&2
    direnv exec "$path" true
else
    echo "fork: direnv is not on PATH — the worktree's dev shell is NOT authorised" >&2
    echo "  run \`direnv allow\` in $path before running anything from the dev shell" >&2
fi

echo
echo "worktree  $path"
echo "branch    $wt_branch"
echo "base      $base_sha ($base)"
echo
echo "pin the base in the agent's prompt, and have it assert before any work:"
echo "  cd $path"
echo "  git merge-base --is-ancestor $base_sha HEAD && [ \"\$(git rev-parse HEAD)\" = $base_sha ]"
