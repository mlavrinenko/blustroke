# Android overlapped speech

[android-diarization.md](android-diarization.md) covers the mode; this page is
the optional pass that separates a short overlap patch and recolours its words.

## What it does

An overlap — a region where two session speakers' runs concur — is labelled
overlap/uncertain by default: the stack cannot tell the voices apart, so it
never guesses one of them. With **Settings -> Diarization -> Separate
overlapped speech** on, the accurate pass cuts a 2 s patch around each overlap
of two session speakers, runs the pinned SepFormer int8 ONNX over it, embeds
each stream through the same speaker extractor, matches the two embeddings to
the patch's two session speakers, and replaces the patch's runs with runs read
off the streams: every 50 ms frame goes to the stream that leads the other by
6 dB, and a frame no stream wins keeps the run it had. The switch is off by
default and downloads the model when it is turned on.

## The model

`sepformer-wsj02mix-int8` — a dynamic int8 quantization of
speechbrain/sepformer-wsj02mix (SepFormer, Apache-2.0), 29.9 MB, hosted by
`dellusional/sepformer-wsj02mix-int8-onnx` and pinned by URL and sha256 in the
catalog. The spike measured its own int8 quantization of the noise-trained
WHAMR export (`spike-an-offline-separator-for-overlapped-speech`); that
quantization is not hosted, and the WHAMR fp32 export is too slow for the phone
(measured RTF 7.4 at two threads against this model's 3.5), so the shipped
model is the WSJ0-2mix one and its clean-speech training is the known weakness.

## Measurement

On the Honor (BMH-AN10, Android 10) with the streaming int8 zipformer, CAM++
and no live layer, over `sample-overlap.wav` (the man's sentence from 0, the
woman's from 3.52 s at 0.4/0.8 gain, 2.0 s of overlap; `sample-overlap.texts`
is the word-level ground truth):

| pass | overall | in the patch | patch wall | peak RSS |
| --- | --- | --- | --- | --- |
| max overlap (historical) | 20/23 (87%) | 2/4 (50%) | — | 350 MB |
| separated | 22/23 (96%) | 3/4 (75%) | 3.7 s (RTF 1.9) | 646 MB |

The first row predates the uncertain label: an overlap word then took the
max-overlap run's colour. Today the same words are labelled overlap/uncertain
and the probe scores them as misses, so the separated row is the comparison
that matters.

A word is scored against the source text that carries it, so only words unique
to one sentence count (23 of the fixture's 26). The separator fixed `ON`,
which the old max-overlap guess gave the man, and could not fix `KEYS`: the
recognizer's timestamp for a garbled word does not always land on the voice
that produced it, and the frame rule follows the audio, not the token. Both
runs label the words outside the patch identically. Reproduce with:

```
just android model sepformer-wsj02mix-int8
just android samples          # writes sample-overlap.wav (needs the TTS lab)
just android install          # builds the separator JNI shim
just android push-models
just android separator-probe
```

`just android separator-probe [BUNDLE] [CAP]` seeds the separator on, the live
layer off, the catalog's default model and the given bundle and cap, drives the
headless WAV probe over the fixture and prints the scores, the patch span, the
per-patch wall time and the peak RSS; it restores the user's preferences and
keeps the full log in `var/separator-probe.log`.

## Limits

- A patch is 2 s at most, centred on the overlap; a longer overlap is only
  partly recoloured.
- RTF ~1.9 at four threads means the colours arrive seconds after the segment;
  live colouring cannot use it.
- The streams are matched to the overlap's two session speakers and never mint
  a third; a patch whose streams do not match two different speakers is
  dropped and the overlap stays uncertain.
- The recognizer's timestamps in a garble can name one speaker's word at the
  other's speech, and the frame rule colours by the audio.
- The JNI shim links against the app's own `libonnxruntime.so`; without
  `just android separator-native` the switch reports itself unavailable.
