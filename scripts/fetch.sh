#!/usr/bin/env bash
#
# `just fetch URL DEST SHA` — fetch a pinned artifact to DEST unless its
# sha256 already matches. A SHA of `unpinned` downloads once and prints the
# hash to record: for a vendor that blocks this host (Nordic answers
# Cloudflare 1009), so the wiring is in place and the first fetch from an
# allowed network pins it. Shared by the asset recipes and `just references`.
set -euo pipefail

url=$1
dest=$2
sha=$3

trap 'rm -f "$dest.part"' EXIT
if [ "$sha" = "unpinned" ]; then
    if [ -f "$dest" ]; then
        exit 0
    fi
elif [ -f "$dest" ] && printf '%s  %s\n' "$sha" "$dest" | sha256sum -c --status -; then
    exit 0
fi
mkdir -p "$(dirname "$dest")"
echo "fetching $url" >&2
curl -fLsS --retry 3 -o "$dest.part" "$url"
if [ "$sha" = "unpinned" ]; then
    echo "unpinned: sha256=$(sha256sum "$dest.part" | cut -d' ' -f1)  $dest" >&2
    echo "  record it in scripts/fetch-references.sh" >&2
else
    printf '%s  %s\n' "$sha" "$dest.part" | sha256sum -c --quiet - >&2
fi
mv "$dest.part" "$dest"
