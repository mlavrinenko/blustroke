#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add profile fixtures for device tests",
  priority: 5,
  tags: ("android",),
  status: done(
    2026,
    9,
    15,
  )[fixture + ProfileBookTest pin + android-profile-fixtures seed verified on the attached debug device],
)

== AS-IS

Device checks start by tapping profiles in by hand. The store can be dumped
but not seeded, so a reproducible run (Russian typing, two layouts, several
languages) depends on manual setup and is not repeatable.


== TO-BE

A tracked fixture file in the app's own tolerant profile encoding, plus a
Just recipe that seeds it onto an attached device through `run-as` on the
debug build and force-stops the app so the store is read fresh. A JVM test
parses the same file with `decodeProfiles`, so the fixture cannot drift from
the codec. Fixture profiles are synthetic and the recipe only touches a
debuggable install.


== Plan

+ Commit a fixture with a US profile, a Russian one and one with two
+ languages, under android/fixtures.
+ Add the JVM test that parses it and pins the resolved active profile.
+ Add `just android-profile-fixtures`, which validates the file through the
+ test, writes shared_prefs/blustroke.xml with run-as, and force-stops the
+ app; fail clearly when no device or a non-debuggable build is attached.
+ Document it in android/README and use it for the layout and language
+ host checks.


== Acceptance

+ On a device with the debug app, the recipe leaves exactly the fixture
+ profiles with the fixture's active one, and no manual tapping.
+ A malformed fixture fails the JVM test and the recipe writes nothing.


== Outcome

- `android/fixtures/profiles.txt` carries a US profile, a Russian one pinned to
  `t-one-ru`, and a bilingual Russian/US one with the `Super+Space` switch
  chord, active on the bilingual, in the app's own store encoding. `:app` wires
  `android/fixtures/` in as a unit-test resource root, so `ProfileBookTest`
  decodes that same file with `decodeProfiles` and pins both the list and the
  resolved active profile; it also re-encodes the pinned list, so a hand-edit
  that drifts from the codec fails.
- `just android-profile-fixtures` validates the fixture through that test,
  merges `profiles`/`active_profile` into the debug app's
  `shared_prefs/blustroke.xml` through `run-as` (leaving the app's other
  settings alone), force-stops the app and compares the read-back
  byte-for-byte. It needs a debuggable install and fails loudly otherwise.
- Verified on the attached Android 10 device: the recipe seeds the three
  profiles with the bilingual active and the app reads them on launch; a
  corrupted fixture fails the JVM test, exits non-zero and leaves the store
  untouched. `just check` and `just android-test` are green.


== Non-goals

- A product import/export UI; fixtures are a maintainer tool.
- Seeding model files; the model recipes stay separate.


== Files

- android/fixtures/profiles.txt
- android/app/src/test/java/com/blustroke/app/ProfileBookTest.kt
- android/app/build.gradle.kts
- Justfile
- android/README.md


== Risks

- `run-as` needs a debuggable build and the app stopped at the right time;
- the SharedPreferences XML is Android's format, not ours, so the recipe
- must fail loudly when it cannot read the file back.

