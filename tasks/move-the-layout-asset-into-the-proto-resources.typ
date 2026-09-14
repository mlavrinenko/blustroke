#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Move the layout asset into the proto resources",
  priority: 4,
  tags: ("android",),
  status: proposed(2026, 9, 14),
  links: related(
    "generate-keyboard-layout-data-from-xkb.typ",
  )[follows the mirror reading the generated data],
)

== AS-IS

The generated asset lives at `android/app/src/main/assets/layouts.txt` and
is read two ways: `LayoutCatalog.load(assets)` opens it through
`AssetManager`, while `android/proto` bundles the same directory as a main
resource (`include("layouts.txt")`, in `android/proto/build.gradle.kts`) so
`UsEnglish` and the golden-vector suite read `/:layouts.txt`. Gradle reads
one source file, but the built APK carries two copies — an Android asset and
a Java resource — and which read path a consumer uses is an accident of its
module.


== TO-BE

The asset lives once, at `android/proto/src/main/resources/layouts.txt`,
owned by the module that both parses it (`Layouts`) and mirrors its `us`
table (`UsEnglish`). `LayoutCatalog` reads the classpath resource instead of
`AssetManager`, so the app and the codec consume the same bytes and the APK
carries one copy. `scripts/generate-layouts.py` writes the new path, and
`.mmz`, the docs and the outdatty scope follow it.


== Plan

+ Move the generator's `ASSET` to
+ `android/proto/src/main/resources/layouts.txt` and drop the
+ `srcDir`/`include` wiring from `android/proto/build.gradle.kts`.
+ Replace `LayoutCatalog.load(assets)` with a classpath load (or delegate to
+ `Layouts.load()`), and update `DictationService` and `DictationController`.
+ Update the read path in `.mmz/config.yaml` (`layout-data`), plus
+ `docs/development.md`, `android/README.md` and `ROADMAP.md`.
+ Run `just layouts` and `just check`; unpack the debug APK and confirm it
+ carries one `layouts.txt`.


== Acceptance

+ `android/proto/src/main/resources/layouts.txt` is the only tracked copy:
+ `git ls-files | grep layouts.txt` returns one path.
+ `just layouts`, `layouts-check`, `android-check` and `android-test` green.
+ The debug APK carries exactly one `layouts.txt` entry.
+ No doc or mmz scope still names `app/src/main/assets/layouts.txt`.


== Non-goals

- Any change to the generated content or its format.
- Moving `languages.txt` or `model-catalog.txt`.


== Files

- scripts/generate-layouts.py
- android/proto/src/main/resources/layouts.txt
- android/proto/build.gradle.kts
- android/app/src/main/java/com/blustroke/app/LayoutCatalog.kt
- .mmz/config.yaml
- docs/development.md
- android/README.md
- ROADMAP.md


== Risks

- `LayoutCatalog.load(assets)` has two app callers; a classpath load removes
- the `AssetManager` parameter, so both call sites and their tests move with
- it.

