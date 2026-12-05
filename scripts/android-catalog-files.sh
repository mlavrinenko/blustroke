#!/usr/bin/env bash
#
# `just android catalog-files MODEL` — print the selected catalog entries as
# `id role name sha256 url` lines. MODEL is a model id, a diarization bundle
# id, a separator id, `all`, or the default `default` (the recognizer the app
# falls back to). A helper for the model recipes, not a user-facing command.
set -euo pipefail

model=$1
catalog=$2

awk -v want="$model" '
    /^[[:space:]]*#/ { next }
    /^[[:space:]]*$/ { next }
    /^\[(model|diarization|separator) / { kind = $1; sub(/^\[/, "", kind); id = $2; sub(/\]$/, "", id); next }
    # `default` is the recognizer the app falls back to, so only a `[model]`
    # section can claim it. A diarization bundle carries its own `default true`
    # for the picker, and letting that win made `just android models` fetch the
    # bundle instead of the recognizer.
    $1 == "default" && $2 == "true" && kind == "model" { def = id; next }
    $1 == "file" {
        n[id]++
        role[id, n[id]] = $2
        name[id, n[id]] = $3
        sha[id, n[id]] = $4
        url[id, n[id]] = $5
        present[id] = 1
    }
    END {
        for (id in present) {
            if (want == "default" && id != def) continue
            if (want != "default" && want != "all" && want != id) continue
            for (i = 1; i <= n[id]; i++) {
                print id, role[id, i], name[id, i], sha[id, i], url[id, i]
            }
        }
    }
' "$catalog"
