#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Probe Moonshine streaming on the Honor",
  priority: 6,
  tags: ("android", "stt"),
  status: done(
    2026,
    9,
    12,
  )[Moonshine probe measured; numbers in ROADMAP phase 4],
)

== AS-IS

- Moonshine Voice publishes a Maven AAR (ai.moonshine:moonshine-voice:0.1.5,
  MIT, arm64-v8a, minSdk 26) with on_text/on_line streaming callbacks, but it
  has never run on the Honor.
- Its Android binding is young and its CPU and memory cost on a 4 GB-class
  phone are unproven.
- sherpa-onnx is measured by the other probe task; there is no comparison yet.


== TO-BE

- The probe app can run Moonshine streaming (tiny, quantized) with the same
  Start/Stop flow and the same metrics as the sherpa probe.
- A comparison table with the sherpa numbers lives in ROADMAP.md under
  phase 4.


== Plan

+ Add the Moonshine Maven dependency to the app module and pick the smallest
  streaming model.
+ Fetch the quantized model from the pinned moonshine-ai asset list, record
  its hash, and push it to the app's external files dir.
+ Wire the same audio feed and metrics (RTF, peak RSS, partial latency) under
  the same logcat tag.
+ Build, install on the Honor, run it, and record the numbers next to sherpa's.


== Acceptance

+ Moonshine transcribes the sample on the Honor and the probe reports RTF and
  peak RSS.
+ ROADMAP.md holds a sherpa-vs-Moonshine table with both sets of numbers.
+ No large binary is committed to git and no Play services are needed.
+ `just check` is green.


== Outcome

- Shipped as `android/moonshine/` (`com.blustroke.moonshine`), a separate APK
  from the sherpa probe, because both bundle a `libonnxruntime.so`; one module
  per engine avoids the duplicate-native clash without `pickFirsts`.
- Model pinned to `download.moonshine.ai/model/tiny-streaming-en/quantized_26_08_21`
  (nine files, ~74 MiB); hashes live in the `android-moonshine-models` recipe.
- On the Honor, 7.12 s sample: RTF 0.437-0.451 (~2.2x realtime), mean partial
  latency 187-194 ms (n=14), peak RSS 436-443 MB, init 159-178 ms, APK 24 MB.
  Live mic partial latency is unconfirmed (silent room, empty transcript).
- Dark, OLED-safe theme added to both probes in the same run.
- Commits c10d482 (probe), 5f691ea (docs and comparison), 9e319fd (dark theme);
  numbers live in ROADMAP.md phase 4.


== Non-goals

- Picking the default engine (that is the decision spike).
- The real dictation UI, foreground service or BLE.
- Bundling models inside the APK.


== Files

- android/
- ROADMAP.md
- CHANGELOG.md


== Risks

- The 0.1.5 Android binding may not expose the streaming callbacks cleanly.
- ONNX Runtime bundled by the AAR grows the APK and its memory footprint.
- Model download needs network; record the hash and a fallback mirror.

