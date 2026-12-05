#!/usr/bin/env bash
#
# `just android models` / `just android model MODEL` — fetch the catalog
# entries into the gitignored android/models/. SELECTOR is a model id, `all`,
# or the default `default`; every file goes through the pinned fetch.
#
# The bytes live once, in the shared state root, keyed by the catalog's own
# sha256: `$BLUSTROKE_STATE/models/<sha256>`. The pin is the cache key, so
# there is no invalidation to get wrong and no version skew between worktrees —
# a file fetched once is valid everywhere, and android/models/ holds hardlinks
# so a worktree pays no bytes for it.
set -euo pipefail

models_root=$1
selector=$2
cache=${BLUSTROKE_STATE:-android/.cache}/models

while read -r id role name sha url; do
    dest="$models_root/$id/$name"
    if [ "$sha" = "unpinned" ]; then
        scripts/fetch.sh "$url" "$dest" "$sha"
        continue
    fi
    scripts/fetch.sh "$url" "$cache/$sha" "$sha"
    mkdir -p "$(dirname "$dest")"
    if [ "$dest" -ef "$cache/$sha" ]; then
        continue
    fi
    # Hardlink when the state root shares a filesystem, copy when it does not.
    ln -f "$cache/$sha" "$dest" 2>/dev/null || cp -f "$cache/$sha" "$dest"
done < <(scripts/android-catalog-files.sh "$selector" android/app/src/main/assets/model-catalog.txt)
find "$models_root" -type f | sort
