#!/usr/bin/env bash
# `just android hotwords-vocab` — regenerate the committed hotword vocab
# assets from the bpe.model each catalog entry pins.
set -euo pipefail

catalog=$1
cache="${BLUSTROKE_STATE:-android/.cache}/cache/hotwords"
assets="android/app/src/main/assets/hotwords"
mkdir -p "$cache" "$assets"
while read -r id unit asset sha url; do
    model="$cache/$id.bpe.model"
    scripts/fetch.sh "$url" "$model" "$sha"
    python3 "${BLUSTROKE_STATE:-android/.cache}/cache/sherpa-onnx/scripts/export_bpe_vocab.py" --bpe-model "$model"
    cp -f "${model%.model}.vocab" "$assets/$asset"
    echo "$asset ($unit, $id): $(sha256sum "$assets/$asset" | cut -d' ' -f1)"
done < <(awk '
    /^[[:space:]]*#/ { next }
    /^[[:space:]]*$/ { next }
    /^\[model / { id = $2; sub(/\]$/, "", id); next }
    $1 == "hotwords" { print id, $2, $3, $4, $5 }
' "$catalog")
git status --short "$assets"
