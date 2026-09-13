#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add profile fixtures for device tests",
  priority: 5,
  tags: ("android",),
  status: proposed(2026, 9, 13),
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


== Non-goals

- A product import/export UI; fixtures are a maintainer tool.
- Seeding model files; the model recipes stay separate.


== Files

- android/fixtures/profiles.txt
- android/app/src/test/java/com/blustroke/app/ProfileBookTest.kt
- Justfile
- android/README.md


== Risks

- `run-as` needs a debuggable build and the app stopped at the right time;
- the SharedPreferences XML is Android's format, not ours, so the recipe
- must fail loudly when it cannot read the file back.

