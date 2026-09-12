# Moonshine Voice (Maven dependency)

Source: `ai.moonshine:moonshine-voice:0.1.5` on Maven Central, from
[moonshine-ai/moonshine](https://github.com/moonshine-ai/moonshine).
License: MIT (declared in the published POM).

Unlike the vendored sherpa-onnx Kotlin API, nothing from Moonshine is copied
into this repo. The `android/moonshine/` module resolves the AAR and its
transitive dependencies (appcompat, material, okhttp, work-runtime) with
Gradle; its native `libmoonshine.so` / `libonnxruntime.so` are packaged into
the moonshine APK. The `android-moonshine-models` recipe fetches the model
separately, pinned by URL and sha256.
