#!/usr/bin/env bash
#
# `just android hotwords-vocab` — regenerate the committed hotword vocab
# assets from the bpe.model each catalog entry pins. The engine's encoder
# reads the vocab text, not the binary model, so the export is committed under
# assets/hotwords/; this script fetches the pinned models (network, like
# `just references`) and re-exports with sherpa's own script, so a new model
# or a sentencepiece bump lands as a reviewable diff. Not a check arm: the
# assets are committed and the export needs network.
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
