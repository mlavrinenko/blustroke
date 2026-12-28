#!/usr/bin/env python3
"""Replay synthetic fixtures through TinyASR's live and file APIs (Linux host)."""

import argparse
import ctypes as c
import gzip
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import wave

RATE = 16000
PACKS = {'en': 'en-ru-uk', 'ru': 'en-ru-uk', 'fr': 'fr-de', 'de': 'fr-de', 'es': 'en-es-it-pt'}


def bind(path):
    api = c.CDLL(path)
    ptr, text, size, num = c.c_void_p, c.c_char_p, c.c_size_t, c.c_uint32
    for name, result, *args in [
        ('version', num), ('load_file', ptr, text, text, text, size), ('free', None, ptr),
        ('session_new', ptr, ptr, text, ptr, num, c.c_int, text, size),
        ('session_push', text, ptr, ptr, size), ('session_finish', text, ptr),
        ('session_free', None, ptr), ('file_new', ptr, ptr, text, num, text, size),
        ('file_push', None, ptr, ptr, size), ('file_finish', None, ptr),
        ('file_next', text, ptr), ('file_free', None, ptr),
    ]:
        fn = getattr(api, 'tinyasr_' + name)
        fn.restype, fn.argtypes = result, args
        setattr(api, name, fn)
    if api.version() != 10:
        raise ValueError('expected TinyASR C API 10')
    return api


def checked(fn, *args):
    error = c.create_string_buffer(512)
    handle = fn(*args, error, len(error))
    if not handle:
        raise ValueError(error.value.decode())
    return handle


def render(words):
    return ''.join(('' if w.get('join') else ' ') + w['text'] for w in words).strip()


def stabilization(words, snapshots):
    """Mean time from word end until its final prefix stops changing (audio clock)."""
    final = render(words)
    stable = len(final)
    ends = [(len(render(words[:i + 1])), word['end']) for i, word in enumerate(words)]
    delay = 0.0
    next_at = snapshots[-1][0]
    for at, text in reversed([(0, '')] + snapshots):
        stable = min(stable, len(os.path.commonprefix([text, final])))
        while ends and ends[-1][0] > stable:
            delay += max(0, next_at - ends.pop()[1])
        next_at = at
    return delay / len(words)


def replay(api, model, lang, pcm, beam):
    live = checked(api.session_new, model, lang, None, beam, 0)
    committed, partial = [], []
    first, erased, previous = None, 0, ''
    snapshots = []
    start = time.perf_counter()
    try:
        step = RATE // 10  # Match the app's 100 ms microphone and WAV ticks.
        for offset in range(0, len(pcm) + step, step):
            count = min(step, len(pcm) - offset)
            if count > 0:
                events = api.session_push(live, c.byref(pcm, offset * c.sizeof(c.c_float)), count)
            else:
                events = api.session_finish(live)
            for event in json.loads(events):
                if event['type'] == 'commit':
                    committed.extend(event['words'])
                    partial = []
                elif event['type'] == 'partial':
                    partial = event['open'] + event['tail']
                    if partial and first is None and count > 0:
                        first = (offset + count) / RATE
                elif event['type'] != 'eou':
                    raise ValueError(event['type'])
            current = render(committed + partial)
            erased += len(previous) - len(os.path.commonprefix([previous, current]))
            previous = current
            snapshots.append((min(offset + step, len(pcm)) / RATE, current))
        elapsed = time.perf_counter() - start
    finally:
        api.session_free(live)
    final = render(committed)
    print(f'  live: {final or "(empty)"}')
    if final:
        delay = stabilization(committed, snapshots)
        print(f'  mean word stabilization {delay:.2f}s, erased {erased}/{len(final)}')
    print(f'  first partial {str(first) + "s" if first is not None else "none"}, RTF {elapsed * RATE / len(pcm):.3f}')
    file = checked(api.file_new, model, lang, beam)
    try:
        api.file_push(file, pcm, len(pcm))
        api.file_finish(file)
        words = []
        while piece := api.file_next(file):
            words.extend(json.loads(piece))
        print('  file:', render(words) or '(empty)')
    finally:
        api.file_free(file)


def evaluate(source, work, beam):
    lib = work / 'libtinyasr.so'
    subprocess.run(['rustc', '--edition=2024', '--crate-name=tinyasr', '--crate-type=cdylib',
                    '--cfg', 'feature="std"', '--cfg', 'feature="c-api"', '-O', '-Cpanic=abort',
                    source / 'src/lib.rs', '-o', lib], check=True)
    api = bind(lib)

    def unpack(name):
        dest = work / name
        if not dest.exists():
            with gzip.open(source / 'models' / (name + '.gz')) as src, dest.open('wb') as out:
                shutil.copyfileobj(src, out)
        return bytes(dest)

    vad = unpack('silero_vad.onnx')
    for tag, pack in PACKS.items():
        model = checked(api.load_file, unpack(pack + '.tzf'), vad)
        try:
            samples = Path('android/models')
            paths = [samples / ('sample.wav' if tag == 'en' else f'sample-{tag}.wav')]
            technical = samples / f'sample-tech-{tag}.wav'
            if technical.exists():
                paths.append(technical)
            for path in paths:
                print(path)
                with wave.open(str(path)) as wav:
                    if wav.getparams()[:3] != (1, 2, RATE) or not wav.getnframes():
                        raise ValueError('expected mono 16 kHz PCM16')
                    data = wav.readframes(wav.getnframes())
                samples16 = memoryview(data).cast('h')
                pcm = (c.c_float * len(samples16))(*(v / 32768 for v in samples16))
                replay(api, model, tag.encode(), pcm, beam)
        finally:
            api.free(model)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='local tinyasr checkout')
    parser.add_argument('--beam', type=int, choices=[1, 4], default=4)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as work:
        evaluate(args.source, Path(work), args.beam)
