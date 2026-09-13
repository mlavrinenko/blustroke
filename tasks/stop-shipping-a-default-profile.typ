#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Stop shipping a default profile",
  priority: 6,
  tags: ("android", "ui"),
  status: done(2026, 9, 13),
)

== AS-IS

The first launch with no stored profiles migrates the global `active_model`
into a `Default` profile, so every install ships a profile the user did not
create and the profiles list is never empty. Profiles are meant to be pure
user content.


== TO-BE

The app creates no profile on its own. With no profiles, dictation resolves
the model from the global choice (`active_model`, falling back to the
catalog default) and the US layout, and the Profiles screen shows an empty
state that explains a profile is one computer and offers Add. The first
profile the user creates starts from the current choices. Nothing rewrites
an existing store.


== Plan

+ Drop the automatic `defaultProfileBook` migration from the controller
+ init; keep the helper for the Add flow to seed from the current model.
+ Make the no-active-profile path resolve the model and the US layout in
+ `DictationController` and `DictationService`.
+ Add the empty state to the Profiles section.
+ JVM tests for the empty book, the Add-from-current path and resolution
+ with no profile; note the change in android/README.


== Acceptance

+ Cleared prefs show an empty Profiles list; dictation still works with the
+ global model and the US layout.
+ A profile appears only when the user adds one, and the first add carries
+ the current model as its starting pin.
+ An existing profile store is left untouched.


== Non-goals

- An onboarding wizard.


== Files

- android/app/src/main/java/com/blustroke/app/Profile.kt
- android/app/src/main/java/com/blustroke/app/ProfileController.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/ProfilesSection.kt
- android/README.md


== Risks

- The empty state must not read as an error, and the no-profile path must
- stay covered by tests so dictation never depends on a profile existing.



== Outcome

Done 2026-09-13. `ProfileController` loads the stored book as-is and seeds
nothing, so an empty book has no active profile. `resolveDictationModel`
resolves a profile through its pin and language and, with none, follows the
global `active_model` (the catalog default when unset); the service defaults
to US English in that case. The Models screen's Activate writes the global
choice when no profile exists, and Delete clears it; the Profiles screen shows
an empty state and `profileDraft` seeds the first add from the model in force.
New JVM cases cover the empty book, an untouched store, global/default
resolution and the draft. `just android-test` and `just check` green.
Committed `6b2384f`.
