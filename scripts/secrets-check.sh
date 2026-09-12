#!/usr/bin/env bash
#
# secrets-check — run gitleaks (default ruleset) over the working tree.
#
# Gitleaks' `dir` scanner walks the filesystem and does not honour
# `.gitignore`, so pointed at the repository root it descends into `target/`
# and other build output — minutes of wasted work, and entropy false positives
# in compiled artifacts. Passing it explicit file arguments does not help:
# `dir` still walks their parent directories. So mirror exactly the files git
# would carry — tracked plus untracked-but-not-ignored, the same set mmz's
# `**` scope hashes — into a throwaway directory and scan that.
#
# Gitleaks runs with its default ruleset: regex plus entropy, no config, no
# network, no telemetry.
#
# Usage: scripts/secrets-check.sh [ROOT]
#
# ROOT defaults to the toplevel of the repository the caller is in, so the
# test suite can point it at a throwaway repo. Exit 0 when clean.
set -euo pipefail

root="${1:-$(git rev-parse --show-toplevel)}"
cd "$root"

mirror=$(mktemp -d)
trap 'rm -rf "$mirror"' EXIT

git ls-files -z --cached --others --exclude-standard \
    | xargs -0 -r cp --parents -t "$mirror" --

cd "$mirror"
gitleaks dir . --no-banner --redact --log-level warn
