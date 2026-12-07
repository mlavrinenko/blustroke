#!/usr/bin/env bash
# check-inputs — fail when an mmz scope glob resolves to nothing.
set -euo pipefail

bad=()
while IFS= read -r glob; do
    [[ $glob == *[\*\?\[]* ]] || continue
    found=$(git ls-files --cached --others --exclude-standard \
        -- ":(glob)$glob" 2>/dev/null)
    [[ -n $found ]] || bad+=("$glob")
done < <(mmz --dump-config=json | jq -r '.scopes[].globs[]')

if ((${#bad[@]} > 0)); then
    printf 'error: a scope glob resolves to nothing: %s\n' "${bad[@]}" >&2
    exit 1
fi
