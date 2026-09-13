#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Localize the app UI",
  priority: 4,
  tags: ("android", "i18n"),
  status: proposed(2026, 9, 13),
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

