#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Split the Settings tab into sections",
  priority: 6,
  tags: ("android", "ui"),
  status: proposed(2026, 9, 13),
  links: related("carry-blustroke-beyond-english-and-one-pc.typ")[beyond v1],
)

== AS-IS

- Settings is one long scrolling page: pairing, theme and the custom colour
  editor, the key registry, the command list, the English row, the Logs entry
  and the Debug card all stack in one column. Finding one setting means
  scrolling past the others, and adding profiles or languages will make it
  worse.

== TO-BE

- Settings is a list of sections. Tapping a row opens a dedicated screen with
  only that subject; the back gesture or button returns to the list. No screen
  needs scrolling to find its own purpose.

== Plan

+ Define the section list (Pairing, Appearance, Keys, Commands, Logs, Debug,
+ About — model and profiles join it from their own tasks).
+ Add a small navigation state (a hand-rolled stack is fine; no new dependency
+ unless it is clearly cheaper) and route each existing composable into its
+ screen without rewriting it.
+ Keep deep state (colour editor, command editor) working across back and
+ process death, and keep the once-per-install overlay untouched.
+ Cover the section registry and the back behavior with JVM tests where the
+ logic is pure.

== Acceptance

+ Settings opens a list; every section opens and returns cleanly.
+ Every function reachable today is still reachable, with no lost state.
+ No section screen requires scrolling to find its primary control.
+ `just android-test` and `just check` are green.

== Non-goals

- New settings or a redesign of the Dictate or Models tabs.
- A settings search.

== Files

- android/app/src/main/java/com/blustroke/app/ui/settings/
- android/README.md

== Risks

- Hand-rolled navigation can break the system back gesture; test it on the
  Honor, not just in a preview.
- Moving composables apart can silently drop remembered state; check the
  colour editor and the command editor specifically.
