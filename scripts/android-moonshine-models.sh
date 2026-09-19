#!/usr/bin/env bash
#
# `just android-moonshine-models` — fetch Moonshine Voice tiny streaming
# English (34M params), the quantized ONNX Runtime (.ort) set the 0.1.5 AAR's
# native catalog names. Nine files, ~74 MiB total; the attention decoder is
# the optional word-timestamp head. Fetched into the gitignored android/models/
# and pushed to the Moonshine probe app's external files dir, never bundled.
set -euo pipefail

base=$1
dest=$2

files=(
    "encoder.ort a8414e1a5dedf9f2093d7680601dd8a9b0433e7020260eafe0e370ead91134ca"
    "adapter.ort 22ecc949e146c49667fda28d102d4e30749a107dc88a396292aa8f277ef1347c"
    "cross_kv.ort 143a36667b8d05fd9d04e8c337b7ee121f37ef299aea6b3d82bdb3d3401950b4"
    "decoder_kv.ort 8852553f312adb6c9aa4d17418015049b30f412209ee569d336548c0044627de"
    "decoder_kv_with_attention.ort c1b41adca4ef75ad8dfdfc71875b5d0ae9be959865a14498da01cbddab8c02b8"
    "frontend.model.ort 5121b561417b638afce0c6c31b760e37c93cf97f80d9b0031aad1fe7b6f25d61"
    "frontend.weights.ort 217da24ac6f522ebf02da8ef288e77d1ac68d50d4a6821433182e4fbf4204bbd"
    "streaming_config.json 74fe5ddebd63b17caf59e8a3b18c17547ff7bce1642050edbb1c3962674f8950"
    "tokenizer.bin 6884b35fd6377d4c4d32336a0bc152f36b64d1e45b6503683cdc238250a8472d"
)
for entry in "${files[@]}"; do
    read -r name sha <<< "$entry"
    scripts/fetch.sh "$base/$name" "$dest/$name" "$sha"
done
ls -lh "$dest"
