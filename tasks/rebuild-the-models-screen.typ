#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Rebuild the Models screen",
  priority: 6,
  tags: ("android", "ui", "stt"),
  status: wip(2026, 9, 12)[rebuilding the Models screen],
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

== Non-goals

- New models, a language picker or a second engine.

== Files

- android/app/src/main/java/com/blustroke/app/ui/models/

== Risks

- The downloader currently reports through callbacks or logs; it may need a
  small observable state to drive the progress UI.
