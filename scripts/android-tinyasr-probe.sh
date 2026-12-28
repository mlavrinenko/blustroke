#!/usr/bin/env bash
# Use a disposable AVD or the installed app on an explicitly selected phone.
# Model and language hints belong to the WAV run, never the user's preferences.
set -euo pipefail

apk=android/app/build/outputs/apk/debug/app-debug.apk
pkg=com.blustroke.app
base=/sdcard/Android/data/$pkg/files
port=5582
mode=${1:-avd}
work=$(mktemp -d)
pid=
cleanup() {
    rm -rf "$work"
    if [ -n "$pid" ]; then
        kill "$pid" 2>/dev/null || true
        wait "$pid" || true
    fi
}
trap cleanup EXIT

if [ "$mode" = device ]; then
    . scripts/android-device.sh
    device_resolve
else
    export ANDROID_SERIAL="emulator-$port"
    export ANDROID_HOME=${ANDROID_EMULATOR_HOME:?}
    export ANDROID_SDK_ROOT=$ANDROID_HOME
    if adb get-state >/dev/null 2>&1; then
        echo "AVD port $port already occupied" >&2
        exit 1
    fi
    unzip -p "$apk" assets/TinyASR-NOTICE
    mkdir -p var/tinyasr
    emulator -avd blustroke-x86_64 -read-only -no-window -no-audio -no-snapshot \
        -no-boot-anim -gpu swiftshader_indirect -port "$port" >var/tinyasr/emulator.log 2>&1 &
    pid=$!
    for _ in {1..90}; do
        kill -0 "$pid" || exit 1
        if adb shell getprop sys.boot_completed 2>/dev/null | grep -q 1; then break; fi
        sleep 1
    done
    adb shell getprop sys.boot_completed | grep -q 1
    adb install -r "$apk"
fi

adb shell mkdir -p "$base/models" "$base/speech-probe"
for id in tinyasr-en-ru-uk zipformer-en-int8 t-one-ru; do
    adb shell mkdir -p "$base/models/$id"
    adb push --sync "android/models/sherpa/$id/"* "$base/models/$id/" >/dev/null
    adb shell chmod -R 755 "$base/models/$id"
done
adb shell chmod 755 "$base/models" "$base/speech-probe"
adb push android/models/sample.wav android/models/sample-ru.wav android/models/sample-tech-{en,ru}.wav "$base/speech-probe/" >/dev/null

probe() {
    local model=$1 tag=$2 file=$3 paced=${4:-false} process log
    just device stop
    adb shell am start -W -n "$pkg/.MainActivity" --ez autorun true --es wavfile "speech-probe/$file" \
        --es probemodel "$model" --es probelanguage "$tag" --es decoding greedy --es hotwords none --ez paced "$paced" >/dev/null
    process=$(adb shell pidof -s "$pkg" | tr -d '\r')
    for _ in {1..90}; do
        log=$(adb logcat -d --pid="$process" -s BlustrokeProbe AndroidRuntime:E)
        if grep -Eq 'peakRSS|run failed|FATAL EXCEPTION|missing |unavailable' <<<"$log"; then break; fi
        sleep 1
    done
    printf '%s\n' "$log"
    grep -Fq "model $model " <<<"$log"
    grep -q 'peakRSS' <<<"$log"
    if [[ $model == tinyasr-* ]]; then
        grep -Fq "TinyASR language $tag," <<<"$log"
        grep -q 'reconstruct matches' <<<"$log"
        grep -Eq 'timeline: [1-9]' <<<"$log"
    fi
}

probe tinyasr-en-ru-uk en sample.wav
probe tinyasr-en-ru-uk ru sample-ru.wav
probe zipformer-en-int8 en sample.wav
probe t-one-ru ru sample-ru.wav
for id in tinyasr-en-ru-uk zipformer-en-int8; do probe "$id" en sample-tech-en.wav; done
for id in tinyasr-en-ru-uk t-one-ru; do probe "$id" ru sample-tech-ru.wav; done

if [ "$mode" = device ]; then
    python3 - "$work/long.wav" <<'PY'
import sys
import wave
with wave.open('android/models/sample-ru.wav') as src, wave.open(sys.argv[1], 'wb') as out:
    out.setparams(src.getparams())
    data = src.readframes(src.getnframes())
    for _ in range(6):
        out.writeframes(data)
        out.writeframes(bytes(src.getframerate() * 4))
PY
    adb push "$work/long.wav" "$base/speech-probe/" >/dev/null
    probe tinyasr-en-ru-uk en sample.wav true
    probe tinyasr-en-ru-uk ru long.wav true
fi
