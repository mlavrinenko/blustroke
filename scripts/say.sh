#!/usr/bin/env bash
#
# say.sh — synthesize the Android WAV-probe fixtures with a TTS server.
#
# The probe measures speech recognition, so the fixtures must be clean,
# natural speech rather than a formant synthesizer. They are generated, never
# committed (this repository is published), and every language gets its own
# 16 kHz mono 16-bit PCM WAV under android/models/ (gitignored).
#
# The server must expose the OpenAI-compatible endpoint
#
#     POST $TTS_URL/v1/audio/speech   {"model": …, "input": …, "voice": …}
#
# and answer with WAV audio. audio.cpp is the reference (the dev lab opens it
# on port 8086); any server with that shape works. Set $TTS_URL to point at
# yours and override $TTS_MODEL / $TTS_VOICE to match what it has loaded:
#
#     TTS_URL=http://localhost:8086 just android samples
#
# The comment block below the function `voice_for` records the model and the
# per-language voice picks. `GET $TTS_URL/v1/audio/voices?model=$TTS_MODEL`
# lists a model's voices; the picks were chosen by round-tripping each
# candidate through the lab's ASR and comparing the transcript (and by ear
# where the ASR is weak). $TTS_VOICE overrides every language's pick.
#
# Usage: scripts/say.sh [--force] <en|ru|de|fr|es|zh|all> [OUTDIR]
#
# OUTDIR defaults to android/models next to this repository. An existing
# fixture is left alone; --force regenerates it. Exits non-zero on an
# unreachable server, a non-2xx answer or a body that is not WAV.
set -euo pipefail

repo="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
outdir="$repo/android/models"
force=
if [ "${1:-}" = "--force" ]; then
    force=1
    shift
fi
want="${1:-}"
if [ -n "${2:-}" ]; then
    outdir="$2"
fi

# A machine-local .env (gitignored) can carry these; an already-exported
# variable wins over the file, so a one-off `TTS_URL=... just android samples`
# still overrides it.
if [ -f "$repo/.env" ]; then
    while IFS='=' read -r key value; do
        case "$key" in
        '' | '#'*) continue ;;
        esac
        if [ -z "${!key:-}" ]; then
            export "$key=$value"
        fi
    done <"$repo/.env"
fi

TTS_URL="${TTS_URL:-http://localhost:8086}"
TTS_MODEL="${TTS_MODEL:-qwen3_tts_1_7b_customvoice_q8_0}"
TTS_VOICE="${TTS_VOICE:-}"

langs=(en ru de fr es zh)

die() {
    echo "say: $*" >&2
    exit 1
}

usage() {
    cat >&2 <<'EOF'
usage: scripts/say.sh [--force] <en|ru|de|fr|es|zh|all> [OUTDIR]
  TTS_URL    speech endpoint base (default http://localhost:8086)
  TTS_MODEL  model id (default qwen3_tts_1_7b_customvoice_q8_0)
  TTS_VOICE  voice override; empty uses the per-language pick
  --force    regenerate fixtures that already exist
EOF
}

# The audited texts, one per wave-1 language. zh-en is the code-switched
# bilingual clip: the zh-en model is measured on it, hence the mix.
text_for() {
    case "$1" in
    en) echo "The quick brown fox jumps over the lazy dog. Blustroke measures speech recognition on the phone and types it on the computer." ;;
    ru) echo "Быстрая коричневая лиса прыгает через ленивую собаку. Блюстроук распознаёт речь на телефоне и печатает её на компьютере." ;;
    de) echo "Der schnelle braune Fuchs springt über den faulen Hund. Blustroke erkennt Sprache auf dem Telefon und tippt sie auf dem Computer." ;;
    fr) echo "Le rapide renard brun saute par-dessus le chien paresseux. Blustroke reconnaît la parole sur le téléphone et la tape sur l'ordinateur." ;;
    es) echo "El rápido zorro marrón salta sobre el perro perezoso. Blustroke reconoce el habla en el teléfono y la escribe en el ordenador." ;;
    zh) echo "快速的棕色狐狸跳过了懒狗。Blustroke 在手机上识别语音，然后把文字输入到电脑上。" ;;
    *) return 1 ;;
    esac
}

# The app reads exactly sample.wav; the per-language clips keep the same
# stem-plus-tag shape so a maintainer can push one over it for an A/B run.
file_for() {
    case "$1" in
    en) echo "sample.wav" ;;
    ru) echo "sample-ru.wav" ;;
    de) echo "sample-de.wav" ;;
    fr) echo "sample-fr.wav" ;;
    es) echo "sample-es.wav" ;;
    zh) echo "sample-zh-en.wav" ;;
    *) return 1 ;;
    esac
}

# Voice picks for qwen3_tts_1_7b_customvoice_q8_0, chosen by round-tripping
# every candidate through the lab's Qwen3-ASR and scoring word error rate
# (aiden/ryan are the model's English voices, serena/vivian the Chinese ones,
# ono_anna Japanese and sohee Korean). aiden is near-perfect on English but
# reads German poorly; ryan wins German, French and Russian (steadiest across
# repeated takes); serena wins Spanish, while vivian alone handles the
# embedded English in the code-switched clip (serena mispronounced it). A
# human ear should still re-confirm French, where the ASR cannot separate
# aiden from ryan.
voice_for() {
    case "$1" in
    en) echo "aiden" ;;
    de | fr | ru) echo "ryan" ;;
    es) echo "serena" ;;
    zh) echo "vivian" ;;
    *) return 1 ;;
    esac
}

command -v curl >/dev/null || die "curl is not on PATH"
command -v jq >/dev/null || die "jq is not on PATH"

converter=
for tool in sox ffmpeg; do
    if command -v "$tool" >/dev/null; then
        converter="$tool"
        break
    fi
done
[ -n "$converter" ] || die "need sox or ffmpeg to convert to 16 kHz mono PCM"

case "$want" in
all) targets=("${langs[@]}") ;;
en | ru | de | fr | es | zh) targets=("$want") ;;
'' | -h | --help)
    usage
    [ -z "$want" ] && exit 2
    exit 0
    ;;
*) die "unknown language '$want' (want: ${langs[*]} or all)" ;;
esac

endpoint="${TTS_URL%/}/v1/audio/speech"
mkdir -p "$outdir"
rawdir="$(mktemp -d)"
trap 'rm -rf "$rawdir"' EXIT

for lang in "${targets[@]}"; do
    text="$(text_for "$lang")" || die "no text for '$lang'"
    file="$(file_for "$lang")" || die "no filename for '$lang'"
    out="$outdir/$file"
    if [ -f "$out" ] && [ -z "$force" ]; then
        echo "say: $out exists, keeping it (use --force to regenerate)"
        continue
    fi
    voice="${TTS_VOICE:-$(voice_for "$lang")}"
    payload="$(jq -n --arg model "$TTS_MODEL" --arg input "$text" --arg voice "$voice" \
        '{model: $model, input: $input, voice: $voice}')"
    raw="$rawdir/$lang.bin"
    code="$(curl -sS -o "$raw" -w '%{http_code}' \
        -H 'Content-Type: application/json' --data-binary "$payload" \
        "$endpoint")" || die "$endpoint is unreachable"
    case "$code" in
    2??) ;;
    *) die "$endpoint answered HTTP $code: $(head -c 300 "$raw")" ;;
    esac
    [ "$(head -c 4 "$raw")" = RIFF ] || die "$endpoint did not answer WAV audio"
    converted="$rawdir/$lang.wav"
    case "$converter" in
    sox) sox "$raw" -c 1 -b 16 "$converted" rate -v 16000 ;;
    ffmpeg) ffmpeg -loglevel error -y -i "$raw" -ar 16000 -ac 1 -c:a pcm_s16le "$converted" ;;
    esac
    mv "$converted" "$out"
    echo "say: wrote $out [$lang, model=$TTS_MODEL voice=$voice]"
done
