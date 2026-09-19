#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Surface the radio long-press in the Models info hint",
  priority: 5,
  tags: ("android",),
  status: done(2026, 9, 20),
)

== AS-IS

The long-press quick device pick is invisible: only TalkBack's long-click
label names it, and the Models (i) hint (`models_info_use`) explains
activation but not the gesture.


== TO-BE

The Models info hint ends with the gesture in all three locales — a
long-press on a model's radio uses its first, best-fitting device at once.
No new string key, so `LocalizationTest`'s key-set check stays as it is.


== Plan

+ Append the sentence to `models_info_use` in `values`, `values-ru` and
  `values-zh-rCN`.
+ Run `just android-test` and `just fix-check`; check the hint renders.


== Acceptance

- All three locales carry the sentence, with no placeholder drift.
- `just android-test` and `just fix-check` are green.


== Non-goals

- No change to the picker sheet's note or any other string.


== Files

- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/strings.xml
- android/app/src/main/res/values-zh-rCN/strings.xml


== Risks

- A too-long hint wraps to many lines; keep it one short sentence.

