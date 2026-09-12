#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild the Models screen",
  priority: 6,
  tags: ("android", "ui", "stt"),
  status: done(2026, 9, 12)[Models screen rebuilt on the pure state holder],
  links: related(
    "redesign-the-phone-app.typ",
  )[implements]
    + depends-on("stand-up-the-compose-shell-and-design-tokens.typ"),
)

== AS-IS

- The model list is a plain set of rows and toasts inside the temporary screen.

== TO-BE

- Rows show name, size, mode (streaming or 2pass), language, measured RTF and
  RAM, and a state (not downloaded, downloading with progress, verifying,
  ready, error).
- Actions are Download, Activate and Delete, with the active entry marked and a
  delete confirmation that names the target; a skeleton covers verification.

== Plan

+ Reuse `ModelCatalog`, `ModelStore`, `ModelDownloader` and `ModelPrefs`; expose
+ download progress as state the screen can collect.
+ Keep delete-while-active falling back to the default, and a wrong hash
+ rejected.

== Acceptance

+ Download, activate, delete and restart behave as today, in the new UI.
+ Progress, verification, error and retry are visible.
+ `just android-test` and `just check` are green.


== Outcome

- Commits 1ad5114 (download progress and verify state), 76e5929 (pure holder),
  0cca9a3 (screen), acf2b6e (docs).
- `ui/models/ModelsState.kt`: `modelRow(entry, installed, active, download,
  error)` with the state precedence verifying → downloading → error → ready →
  missing, a label/glyph/tone, percent and bytes, the offered actions (the
  default never deletes; an in-flight row offers none) and
  `deleteMessage(name)`; plus `modelsNote`/`modelMeta`. 10 JVM tests.
- Reused `ModelCatalog`/`ModelStore`/`ModelDownloader`/`ModelPrefs`/
  `ModelSelection` and the `ModelPhase` gate; the only downloader change is an
  optional `onVerifying` hook, with the `.part`-then-rename and sha256 path
  untouched. `just android-test`, `just android-build` and `just check` are
  green.
- The `pm clear` fresh-install check on the Honor waits on the maintainer's
  install tap.


== Non-goals
- New models, a language picker or a second engine.

== Files

- android/app/src/main/java/com/blustroke/app/ui/models/

== Risks

- The downloader currently reports through callbacks or logs; it may need a
  small observable state to drive the progress UI.
