#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Let a profile list several languages",
  priority: 6,
  tags: ("android",),
  status: done(2026, 9, 13),
)

== AS-IS

A profile stores one `Language`. The model resolver then picks a
single-language model, so a machine where the user works in more than one
language needs a profile per language, and the user has to switch profiles
to switch language even though the computer is the same.


== TO-BE

A profile lists the languages its machine uses, in preference order. The app
treats the list as the user's preference and resolves the model against all
of it: a pin wins when it covers the set, otherwise an entry covering the
most languages wins, and the profile states which languages the chosen model
can actually switch. With no entry covering the set the session uses the
first language and says so. Typing mixed scripts is the layout task's job,
not this one.


== Plan

+ Widen the profile's single language into `languages: List<Language>` with
+ tolerant encode/decode and a migration from the old single tag.
+ Resolve the model against the whole list in `resolveProfileModel` and
+ report the languages the chosen entry cannot switch.
+ Settings: ordered chips (add, remove, reorder) and the honest note when no
+ entry covers the set.
+ JVM tests: encode/decode, migration, resolution for zero/one/many
+ languages, and the note text.


== Acceptance

+ A profile with [en, ru] persists across restart and resolves to an entry
+ that covers both when the catalog has one, naming what it cannot switch.
+ A one-language profile behaves exactly as today.
+ The model picker filters against the whole list.


== Non-goals

- Recognizing languages mixed inside one utterance; that is the streaming
  model and 2-pass work, not the profile.
- Automatic language detection.


== Files

- android/app/src/main/java/com/blustroke/app/Profile.kt
- android/app/src/main/java/com/blustroke/app/ProfileController.kt
- android/app/src/main/java/com/blustroke/app/ModelSelection.kt
- android/app/src/main/java/com/blustroke/app/DictationController.kt
- android/app/src/main/java/com/blustroke/app/DictationService.kt
- android/app/src/main/java/com/blustroke/app/ui/settings/ProfilesSection.kt


== Risks

- A language list suggests the engine switches languages when it does not;
- the profile note must say what the model really covers.


== Progress

2026-09-13: landed. `Profile.languages` is an ordered preference list with a
tolerant comma-separated encoding, and a one-tag store migrates to a
one-language list on read. `resolveProfileModel` resolves against the whole
list — a pin only when it covers every entry, else the entry covering the most,
the catalog default breaking the tie, the catalog default when nothing covers
the first language — and `profileModelNote` names what the chosen entry cannot
switch to. The editor has ordered add/remove/reorder rows, filters pins to
entries covering the whole list, and shows the note; the Models screen refuses
an explicit activation that misses any listed language; the WAV probe and the
About line follow the first language. Hardware-verified on the Honor: the
pre-existing store's single-tag `Rus` profile decoded to Russian, adding
English showed "Streaming Russian T-one covers Russian; cannot switch to
English.", and the saved `ru,en` list survived a force-stop and relaunch.
`just android-test`, `just check` and `just android-build` are green. The doc
edits hit the line caps: the maintainer accuracy procedure moved to
`docs/android-accuracy.md` and the append-only changelog got a recorded
400-line ceiling until the 0.1.0 release split.
