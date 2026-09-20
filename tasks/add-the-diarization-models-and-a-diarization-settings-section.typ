#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add the diarization models and a Diarization settings section",
  priority: 6,
  tags: ("android", "stt", "diarization"),
  status: done(
    2026,
    9,
    20,
  )[catalog bundle pinned and verified on the Honor; toggle, install, cap, colours and format persist. The catalog's 192 MB RSS figure is a documented estimate: the measurement child replaces it with the measured peak. The enabled state is exposed through the controller for the Dictate screen, whose rendering is the next child.],
  links: related(
    "add-opt-in-speaker-diarization.typ",
  )[child of the diarization umbrella],
)

== AS-IS

The catalog carries recognizers only (`mode streaming` or `2pass`), exactly
one entry is the default, and `ModelCatalog.kt` throws on an unknown mode.
The pyannote segmentation model and the speaker-embedding extractor that the
vendored `OfflineSpeakerDiarization` needs are nowhere in the tree, nothing
downloads them, and there is no setting, speaker cap, color choice or memory
check.

== TO-BE

The catalog names a diarization bundle pinned by sha256 like every model:
pyannote segmentation 3.0 int8 (about 1.5 MB, MIT) and the 3D-Speaker
ERes2Net-base 200k 16k-common embedding extractor (about 39.6 MB, licence to
confirm). `just android model <id>` and the in-app downloader fetch and
verify it, and Settings gets a Diarization section: master toggle, install
row with progress, speaker cap from 2 to 8 (default 8), eight editable
speaker colors checked for contrast against the active theme, and an export
format. The toggle is refused with a stated reason, never silently, when the
estimated resident set (active streaming model plus second pass plus
diarization) does not fit the device's available RAM.

== Plan

+ Extend the catalog with the diarization bundle and teach `ModelCatalog` to
  parse it without relaxing the recognizer invariants (one default, language
  coverage), reusing `ModelStore` and the downloader.
+ Add `DiarizationPrefs` (enabled, cap, colors, format) and a pure
  `diarizationProblem` beside `secondPassProblem`: catalog memory figures
  plus `ActivityManager.MemoryInfo`, with unit tests on the boundary.
+ Build the Settings section on the existing pattern (toggle, install,
  progress, delete, cap stepper, color editor with `ColorContrast`, format
  picker) and add all strings to en, ru and zh.
+ Measure the bundle's peak RSS on the Honor and put the measured value in
  the catalog before the gate is trusted there.

== Acceptance

+ From a fresh install, enabling diarization offers the download, verifies
  the hash, survives a restart and is visible to the Dictate screen.
+ A device short of RAM shows the refusal reason instead of enabling the
  mode; a test pins the boundary.
+ Colors are contrast-checked against the active theme; every new string
  exists in en, ru and zh; `just check` and `just android test` are green.

== Non-goals

- The engine that consumes the models (the next child).
- Live colors, cloud, and a second diarizer choice.

== Files

- android/app/src/main/assets/model-catalog.txt
- android/app/src/main/java/com/blustroke/app/ModelCatalog.kt
- android/app/src/main/java/com/blustroke/app/ModelSelection.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/SettingsNav.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/app/src/main/res/values/strings.xml
- Justfile
- .just/android.just

== Risks

- The Honor reports 7.7 GB total but only about 4 GB available in checks; the
  gate must use available memory with a margin, never total.
- Embedding quality on Russian is unmeasured; the fallbacks (CAM++ zh-en at
  28.3 MB, TitaNet-small at 40.3 MB) must stay one catalog line away.
- The weights' own licence files still need reading before the pins land.
- A new catalog mode can drift the Justfile parser and the app parser; the
  existing one-file contract must keep covering the new entry.
