#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Ship firmware updates without the repo",
  priority: 5,
  tags: ("release", "docs", "android", "firmware"),
  status: done(
    2026,
    9,
    14,
  )[release attaches the firmware ELF; app and README flash it with nrfdfu],
)

== AS-IS

The app tells users to flash by cloning the repository: `Pairing.kt:39` says
"Plug the dongle into the PC and run `just flash`.", `strings.xml:26` says
"Dongle firmware is older; run `just flash` to enable Send.",
`DictateState.kt:239` shows "v0 (old — just flash)", and
`FrameTransport.kt:270` says "flash the dongle". The release workflow
(`.github/workflows/release.yml`) builds only the host CLI and publishes to
crates.io; it attaches no firmware image, and `nrfdfu` is built only inside
the Nix dev shell, so a non-developer cannot obtain an image or a flasher.


== TO-BE

A tagged release publishes the dongle firmware image (`.hex` or `.bin`) as a
release asset, and the user-facing instructions flash it with `nrfdfu`
without cloning or invoking Nix. In-app copy names the release page and the
image, never `just flash`; the first-run pairing step describes a normal
first run, not a firmware build.


== Plan

+ Add a release job step that builds the firmware through
  `nix develop --command just firmware-release` and uploads the image to the
  GitHub release beside the CLI binaries.
+ Decide and document how a non-developer gets `nrfdfu` (a prebuilt release
  binary, or a pinned install path) and put it in the release notes.
+ Rewrite the app strings and `PAIRING_STEPS` to point at the release page,
  and change old-firmware copy to "download the latest firmware and flash
  with nrfdfu".
+ Update `docs/firmware.md` and `docs/development.md`: the maintainer recipe
  stays, the user path is the downloaded release image.
+ Dry-run the release path on a pre-release tag and flash the downloaded
  image on a machine without the repo or Nix.


== Acceptance

+ A release page carries a firmware image downloadable without the
  repository.
+ The documented `nrfdfu <downloaded-image>` command flashes it on a clean
  machine with no clone and no Nix.
+ No app string or user-facing doc mentions `just flash`.
+ The maintainer `just flash` path still works.


== Non-goals

- OTA or BLE DFU: the Open Bootloader is USB CDC ACM only, so a wireless
  update would need a different bootloader and memory map.
- An in-app flasher; that is a separate USB-OTG spike if it is ever wanted.


== Files

- .github/workflows/release.yml
- android/app/src/main/res/values/strings.xml
- android/app/src/main/java/com/blustroke/app/ui/settings/Pairing.kt
- android/app/src/main/java/com/blustroke/app/ui/dictate/DictateState.kt
- android/app/src/main/java/com/blustroke/app/FrameTransport.kt
- docs/firmware.md
- docs/development.md
- README.md


== Risks

- The release workflow publishes to crates.io, which is irreversible; add the
  firmware independently or exercise it on a non-publishing tag.
- The current pairing step conflates first-run with firmware flashing; keep
  the two stories separate.


== Outcome

- A tagged release builds `just firmware-release` in its own Nix job and
  uploads the ELF as `blustroke-firmware.elf` beside the CLI binaries
  (`.github/workflows/release.yml`); the crates.io publish now waits on it,
  and the release body carries the `nrfdfu` install-and-flash steps. The
  firmware job only builds and uploads, so it never publishes.
- The app copy no longer names `just flash`: the five SW1 steps move from
  Kotlin literals into `pairing_step_*` string resources and describe a
  normal first run, and the old-firmware badge, the metrics sheet row and the
  transport error point at the release image and `nrfdfu` (`strings.xml`,
  `Pairing.kt`, `DictateState.kt`, `FrameTransport.kt`; the state test
  follows).
- README, `docs/firmware.md` and `docs/development.md` document
  `cargo install nrfdfu --version 0.2.1 --locked` and
  `nrfdfu blustroke-firmware.elf` as the path on a clean machine with no
  clone and no Nix; the maintainer `just flash` recipe is untouched.
- Commits `14d2f66` (ci), `3c8a459` (android), `c463cbf` (docs), and this
  task close.
- Verified without hardware: `.github/workflows/release.yml` parses under
  PyYAML; `just firmware-release` builds the ELF at the path the job copies;
  `just android-test`, `just lint-kotlin`, `just check` and `just fix-check`
  green, with outdatty re-confirmed for the `android-build`, `cli-docs`,
  `dev-docs` and `firmware-build` dependents. No app string or top-level
  user-facing doc names `just flash`; the recipe stays in the developer docs.
- Left to the maintainer: dry-run the release path on a pre-release tag and
  flash the downloaded image on a clean machine without the repo or Nix — no
  tag, push or hardware here.

