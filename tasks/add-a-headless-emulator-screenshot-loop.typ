#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Add a headless emulator screenshot loop",
  priority: 5,
  tags: (),
  status: done(2026, 9, 18)[landed in 89b3ebc],
)

== AS-IS

UI changes are validated by compile, lint and JVM tests only; seeing the
app rendered needs a physical phone and a human. The dev shell composes the
Android SDK with includeEmulator = false and includeSystemImages = false
(flake.nix:59-60), so no emulator binary or system image exists, and no
recipe boots, installs, navigates and captures.


== TO-BE

`just android-screens` boots a headless x86_64 AVD (the host has /dev/kvm),
waits for boot, installs the debug build, walks the Dictate, Models and
Settings destinations, captures PNGs into the gitignored var/screens/, and
shuts the emulator down. The dev shell carries the emulator and one pinned
system image, so a UI change can be rendered and handed to a review
sub-agent without touching a phone.


== Plan

- Add the emulator and an x86_64 system image to the dev shell (either by
  composing them into androidSdk or as a separate androidenv package), and
  verify `emulator -list-avds` works in the dev shell.
- Write the recipe: create the AVD once under ANDROID_USER_HOME, boot
  `emulator -avd <name> -no-window -no-audio -gpu swiftshader_indirect`,
  poll `sys.boot_completed`, run the install, `am start`, tap the three
  destinations, `exec-out screencap`, then kill the emulator.
- Ignore the AVD and the screenshots (var/), document the recipe in
  android/README.md, and run just outdatty-update.


== Acceptance

- `just android-screens` produces a Dictate, a Models and a Settings PNG
  from a cold start with no phone attached, and leaves no emulator running.
- The screenshots land in a gitignored path; no serial, address or speech
  content is ever committed.
- just check stays green and the README documents the loop.


== Non-goals

- none

== Files

- flake.nix
- Justfile
- .gitignore
- android/README.md
- scripts/


== Risks

- The emulator and a system image add several GB to the dev-shell closure;
  if substituters are slow, wait and report rather than adding a mirror.
- A fresh AVD has no downloaded models and no devices, so Models shows the
  download state and Devices is empty; seed fixtures in the recipe when a
  populated screen matters.
- Headless GPU rendering can differ slightly from a phone; treat the PNGs
  as layout evidence, not colour truth.


== Outcome

- Commit 89b3ebc. `just android-screens` captured Dictate, Models and Settings
  from a cold boot and left no emulator running; `just check` stayed green.

