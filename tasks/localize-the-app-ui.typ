#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Localize the app UI",
  priority: 4,
  tags: ("android", "i18n"),
  status: done(
    2026,
    9,
    14,
  )[per-app lang selector (ru/zh) + extraction guard in android-test; Honor check deferred],
  links: related(
    "carry-blustroke-beyond-english-and-one-pc.typ",
  )[the UI should follow the languages a profile targets],
)

== AS-IS

Every user-facing string in the app is English only, while a profile already
carries a language and a host layout, and the roadmap targets ru, zh and the
de/fr/es layouts. A user dictating Russian or Chinese still reads an English
interface.


== TO-BE

The app localizes its UI for at least the languages it recognizes, with an
English source locale and per-locale resource files, so the chrome matches
what the user dictates and picks. A per-app language override is available
where the platform supports it.


== Plan

+ Extract any user-facing Compose literal into `strings.xml` and note the
  few that cannot be (format strings, the pairing steps).
+ Add `values-ru/` and a CJK locale; translate the shipped strings.
+ Add a language selector using Android's per-app language API with a
  fallback for Android 10.
+ Check on the Honor that switching locale leaves no English chrome.


== Acceptance

+ Switching the app language to ru (and zh) shows no English chrome.
+ No user-facing literal remains outside the resource files; a review or a
  lint catches a new one.
+ The pairing, models and settings screens are all covered.


== Outcome

- Every user-facing Compose/Kotlin literal now lives in `res/values/strings.xml`
  (English source) referenced via `stringResource`/`getString`; new `values-ru`
  and `values-zh-rCN` folders carry exact-key translations. `UiText` centralizes
  the pairs the screens reuse.
- A per-app language selector (`AppLanguage`, Settings -> Language) drives
  Android 13+ through `LocaleManager` + `locales_config`, and Android 10-12
  through `LanguagePrefs` plus an `attachBaseContext` locale override in
  `MainActivity`, so the Honor (Android 10) follows the pick on the next start.
- `LocalizationTest` guards against rot inside `just android-test`: every
  translated locale must carry exactly the default key set, keep the same
  format placeholders, and no `Text`/`contentDescription` literal with a letter
  stays hard-coded (a deliberately narrow regex; templates and arguments fall
  to review).
- `just android-test`, `just lint-kotlin`, `just check` and `just fix-check`
  green. Switching locale on the Honor to confirm no English chrome remains is
  left to the maintainer.

== Non-goals

- Translating model names or recognition output.


== Files

- android/app/src/main/res/values/strings.xml
- android/app/src/main/res/values-ru/
- android/app/src/main/java/com/blustroke/app/
- android/README.md


== Risks

- Compose literals in Kotlin bypass resources; the extraction step is the
  part that rots without a check.

