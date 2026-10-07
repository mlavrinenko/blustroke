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
# Three targets are diarization fixtures, concatenated from the per-language
# clips so they need no server of their own and a re-run stays offline:
#
#   two          English, Chinese, English
#   two-en-ru    English, Russian, English
#   four-voices  English, Russian, Chinese, Spanish, one voice each
#
# Each writes its WAV beside a turn table (`sample-two-voices[-en-ru].turns`,
# `sample-four-voices.turns`: `start end speaker` lines) that the headless
# diarization probe scores its labels against. The voices are the
# per-language picks, never one engine voice pitched around: two renders of
# one engine do not separate.
#
# `overlap` is the separator fixture: two voices mixed over each other, with
# a turn table whose turns overlap and a `.texts` table (`start end speaker
# text`) the separator probe scores against — a word inside an overlap
# belongs to the source whose text carries it, which a turn table alone
# cannot say.
#
# Usage: scripts/say.sh [--force] <en|ru|de|fr|es|zh|two|two-en-ru|four-voices|overlap|all> [OUTDIR]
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
usage: scripts/say.sh [--force] <en|ru|de|fr|es|zh|two|two-en-ru|four-voices|overlap|interruption|all> [OUTDIR]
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

# The converter is only needed when a language fixture is actually synthesized,
# so the `two` target (a concatenation) runs without sox or ffmpeg.
converter=
pick_converter() {
    [ -n "$converter" ] && return 0
    for tool in sox ffmpeg; do
        if command -v "$tool" >/dev/null; then
            converter="$tool"
            return 0
        fi
    done
    die "need sox or ffmpeg to convert to 16 kHz mono PCM"
}

case "$want" in
all)
    targets=("${langs[@]}")
    two=1
    two_en_ru=1
    four_voices=1
    overlap=1
    interruption=1
    ;;
en | ru | de | fr | es | zh) targets=("$want") ;;
two)
    targets=()
    two=1
    ;;
two-en-ru)
    targets=()
    two_en_ru=1
    ;;
four-voices)
    targets=()
    four_voices=1
    ;;
overlap)
    targets=()
    overlap=1
    ;;
interruption)
    targets=()
    interruption=1
    ;;
'' | -h | --help)
    usage
    [ -z "$want" ] && exit 2
    exit 0
    ;;
*) die "unknown language '$want' (want: ${langs[*]}, two, two-en-ru, four-voices, overlap, interruption or all)" ;;
esac

endpoint="${TTS_URL%/}/v1/audio/speech"
mkdir -p "$outdir"
rawdir="$(mktemp -d)"
trap 'rm -rf "$rawdir"' EXIT

# Fetch one line of speech and convert it to the 16 kHz mono 16-bit WAV at $3.
synthesize() { # $1 voice, $2 text, $3 out
    local voice=$1 text=$2 out=$3 code raw converted
    local payload
    pick_converter
    payload="$(jq -n --arg model "$TTS_MODEL" --arg input "$text" --arg voice "$voice" \
        '{model: $model, input: $input, voice: $voice}')"
    raw="$rawdir/raw.wav"
    code="$(curl -sS -o "$raw" -w '%{http_code}' \
        -H 'Content-Type: application/json' --data-binary "$payload" \
        "$endpoint")" || die "$endpoint is unreachable"
    case "$code" in
    2??) ;;
    *) die "$endpoint answered HTTP $code: $(head -c 300 "$raw")" ;;
    esac
    [ "$(head -c 4 "$raw")" = RIFF ] || die "$endpoint did not answer WAV audio"
    converted="$(mktemp "$rawdir/conv.XXXXXX.wav")"
    case "$converter" in
    sox) sox "$raw" -c 1 -b 16 "$converted" rate -v 16000 ;;
    ffmpeg) ffmpeg -loglevel error -y -i "$raw" -ar 16000 -ac 1 -c:a pcm_s16le "$converted" ;;
    esac
    mv "$converted" "$out"
}

for lang in "${targets[@]}"; do
    text="$(text_for "$lang")" || die "no text for '$lang'"
    file="$(file_for "$lang")" || die "no filename for '$lang'"
    out="$outdir/$file"
    if [ -f "$out" ] && [ -z "$force" ]; then
        echo "say: $out exists, keeping it (use --force to regenerate)"
        continue
    fi
    voice="${TTS_VOICE:-$(voice_for "$lang")}"
    synthesize "$voice" "$text" "$out"
    echo "say: wrote $out [$lang, model=$TTS_MODEL voice=$voice]"
done

# The diarization fixtures: turns over distinct voices, [gap] seconds of
# silence between them, with the turn table the probe scores against. The
# turns are concatenated here rather than by sox/ffmpeg so the same code
# writes the boundaries it knows. $1 is the output stem, $2 the gap, then
# alternating speaker/path pairs: `voices_fixture sample-two-voices 2.5 1 "$en" 2 "$zh" 1 "$en"`.

voices_fixture() {
    local stem="$1"
    local gap="$2"
    shift 2
    local out="$outdir/$stem.wav"
    local turns="$outdir/$stem.turns"
    if [ -f "$out" ] && [ -f "$turns" ] && [ -z "$force" ]; then
        echo "say: $out exists, keeping it (use --force to regenerate)"
        return
    fi
    python3 - "$out" "$turns" "$gap" "$@" <<'PY'
import sys
import wave

out, turns_path, gap = sys.argv[1], sys.argv[2], float(sys.argv[3])
args = sys.argv[4:]
sources = [(int(args[i]), args[i + 1]) for i in range(0, len(args), 2)]
frames = []
rate = None
at = 0.0
rows = []
for index, (speaker, path) in enumerate(sources):
    with wave.open(path, "rb") as source:
        rate = source.getframerate()
        data = source.readframes(source.getnframes())
    start = at
    frames.append(data)
    at += len(data) / (2 * rate)  # 16-bit mono
    rows.append((start, at, speaker))
    if index < len(sources) - 1:
        frames.append(b"\x00" * (int(gap * rate) * 2))
        at += gap
with wave.open(out, "wb") as sink:
    sink.setnchannels(1)
    sink.setsampwidth(2)
    sink.setframerate(rate)
    sink.writeframes(b"".join(frames))
with open(turns_path, "w", encoding="utf-8") as handle:
    for start, end, speaker in rows:
        handle.write(f"{start:.2f} {end:.2f} {speaker}\n")
print(f"say: wrote {out} and {turns_path} [{len(rows)} turns]")
PY
}

# English, Chinese, English: the original two-voice fixture.
two_voices() {
    local en="$outdir/$(file_for en)"
    local zh="$outdir/$(file_for zh)"
    for source in "$en" "$zh"; do
        [ -f "$source" ] || die "missing $source; run 'scripts/say.sh en zh' first"
    done
    voices_fixture sample-two-voices 2.5 1 "$en" 2 "$zh" 1 "$en"
}

# English, Russian, English: the mixed-language fixture.
two_voices_en_ru() {
    local en="$outdir/$(file_for en)"
    local ru="$outdir/$(file_for ru)"
    for source in "$en" "$ru"; do
        [ -f "$source" ] || die "missing $source; run 'scripts/say.sh en ru' first"
    done
    voices_fixture sample-two-voices-en-ru 2.5 1 "$en" 2 "$ru" 1 "$en"
}

# English, Russian, Chinese, Spanish: one turn per voice, the four-language
# fixture every bundle is measured on.
four_voices() {
    local sources=()
    local lang path
    for lang in en ru zh es; do
        path="$outdir/$(file_for "$lang")"
        [ -f "$path" ] || die "missing $path; run 'scripts/say.sh en ru zh es' first"
        sources+=("$path")
    done
    voices_fixture sample-four-voices 2.5 \
        1 "${sources[0]}" 2 "${sources[1]}" 3 "${sources[2]}" 4 "${sources[3]}"
}

# A short second-voice interjection between two parts of the first voice's
# turn, with 0.4 s gaps: the fixture pins that a sub-second turn survives as
# its own turn instead of being bridged into the pause. ryan is the second
# English voice (aiden reads the en clip), so the two speakers stay distinct.
interruption_fixture() {
    local en="$outdir/$(file_for en)"
    [ -f "$en" ] || die "missing $en; run 'scripts/say.sh en' first"
    local interjection="$rawdir/interruption-interjection.wav"
    synthesize ryan "No, wait!" "$interjection"
    voices_fixture sample-interruption 0.4 1 "$en" 2 "$interjection" 1 "$en"
}

# Two voices over each other: the man's sentence from zero and the woman's
# starting two seconds before it ends. The gains differ on purpose (man 0.4,
# woman 0.8): the recognizer follows the louder voice through an overlap, so
# an even mix transcribes only the first speaker and the probe would never
# see a word the separator could recolour. Beside the WAV go the overlapping
# turn table and the `.texts` table the separator probe scores against.
overlap_fixture() {
    local out="$outdir/sample-overlap.wav"
    local turns="$outdir/sample-overlap.turns"
    local texts="$outdir/sample-overlap.texts"
    if [ -f "$out" ] && [ -f "$turns" ] && [ -f "$texts" ] && [ -z "$force" ]; then
        echo "say: $out exists, keeping it (use --force to regenerate)"
        return
    fi
    local man_text="The quick brown fox jumps over the lazy dog. I will send the report before the meeting starts."
    local woman_text="I left the keys on the kitchen table this morning. Please call me when you reach the office."
    synthesize "$(voice_for en)" "$man_text" "$rawdir/overlap-man.wav"
    synthesize serena "$woman_text" "$rawdir/overlap-woman.wav"
    python3 - "$rawdir/overlap-man.wav" "$rawdir/overlap-woman.wav" "$out" "$turns" "$texts" "$man_text" "$woman_text" <<'PY'
import array
import sys
import wave

man_path, woman_path, out, turns_path, texts_path, man_text, woman_text = sys.argv[1:8]
MAN_GAIN, WOMAN_GAIN = 0.4, 0.8


def load(path):
    with wave.open(path, "rb") as source:
        return source.getframerate(), array.array("h", source.readframes(source.getnframes()))


rate, man = load(man_path)
woman_rate, woman = load(woman_path)
if rate != woman_rate or rate != 16000:
    raise SystemExit(f"expected two 16 kHz clips, got {rate} and {woman_rate}")
overlap = int(2.0 * rate)
start = len(man) - overlap
total = max(len(man), start + len(woman))
mixed = array.array("h", [0]) * total
for i, sample in enumerate(man):
    mixed[i] += int(sample * MAN_GAIN)
for i, sample in enumerate(woman):
    mixed[start + i] += int(sample * WOMAN_GAIN)
with wave.open(out, "wb") as sink:
    sink.setnchannels(1)
    sink.setsampwidth(2)
    sink.setframerate(rate)
    sink.writeframes(mixed.tobytes())
with open(turns_path, "w", encoding="utf-8") as handle:
    handle.write(f"0.00 {len(man) / rate:.2f} 1\n")
    handle.write(f"{start / rate:.2f} {total / rate:.2f} 2\n")
with open(texts_path, "w", encoding="utf-8") as handle:
    handle.write(f"0.00 {len(man) / rate:.2f} 1 {man_text}\n")
    handle.write(f"{start / rate:.2f} {total / rate:.2f} 2 {woman_text}\n")
print(f"say: wrote {out}, {turns_path} and {texts_path} [{total / rate:.2f}s, {overlap / rate:.1f}s overlap]")
PY
}

if [ -n "${two:-}" ]; then
    two_voices
fi

if [ -n "${two_en_ru:-}" ]; then
    two_voices_en_ru
fi

if [ -n "${four_voices:-}" ]; then
    four_voices
fi

if [ -n "${overlap:-}" ]; then
    overlap_fixture
fi

if [ -n "${interruption:-}" ]; then
    interruption_fixture
fi
