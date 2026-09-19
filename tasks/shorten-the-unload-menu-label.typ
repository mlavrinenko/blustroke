#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Shorten the unload menu label",
  priority: 5,
  tags: ("android", "ui"),
  status: done(2026, 9, 19),
)

== Repro

Open the Dictate overflow: `Unload model from memory` is the longest entry
in a menu whose peers are `Copy transcript`, `Save transcript`, `Clear
transcript` and `Delete last phrase`; the user asked for the short form.


== AS-IS

`unload_model` reads `Unload model from memory` in `values/strings.xml`,
with `Выгрузить модель из памяти` and `从内存中卸载模型` beside it.


== TO-BE

The label reads `Unload model` (Russian `Выгрузить модель`, Chinese
`卸载模型`), and the android README names the same short label.


== Plan

+ Shorten the three locale strings.
+ Update the README's overflow item name.
+ Run `just android-test` (locale parity) and `just check`.


== Acceptance

+ All three locales carry the short label and the parity test passes.
+ just android-test, just android-check and just check are green.


== Non-goals

- Renaming the action or its log line: only user-facing menu text changes.


== Files

- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml
- android/README.md


== Risks

- none


== Outcome

- Commit d466002 (the label), with the outdatty `android-build` re-confirmation.
- The three locales carry `Unload model` / `Выгрузить модель` / `卸载模型`, and
  the android README names the same label. The locale-parity test stays green;
  `just check` and `just fix-check` are green.
