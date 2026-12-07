#!/usr/bin/env bash
# secrets-check — run gitleaks (default ruleset) over the working tree.
set -euo pipefail

root="${1:-$(git rev-parse --show-toplevel)}"
cd "$root"

mirror=$(mktemp -d)
trap 'rm -rf "$mirror"' EXIT

git ls-files -z --cached --others --exclude-standard \
    | xargs -0 -r cp --parents -t "$mirror" --

cd "$mirror"
gitleaks dir . --no-banner --redact --log-level warn
