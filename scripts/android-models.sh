#!/usr/bin/env bash
#
# `just android models` / `just android model MODEL` — fetch the catalog
# entries into the gitignored android/models/. SELECTOR is a model id, `all`,
# or the default `default`; every file goes through the pinned fetch.
set -euo pipefail

models_root=$1
selector=$2

while read -r id role name sha url; do
    scripts/fetch.sh "$url" "$models_root/$id/$name" "$sha"
done < <(scripts/android-catalog-files.sh "$selector" android/app/src/main/assets/model-catalog.txt)
find "$models_root" -type f | sort
