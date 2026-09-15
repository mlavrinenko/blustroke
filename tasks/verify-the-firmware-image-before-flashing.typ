#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Verify the firmware image before flashing",
  priority: 5,
  tags: ("release", "firmware", "security"),
  status: done(
    2026,
    9,
    16,
  )[sha256 published beside the image; release job re-checks the artifact and the body's '&&' refuses a modified download; byte-flip dry-run prints FAILED and aborts; just check green. A real tag release is the remaining verification.],
  links: depends-on("ship-firmware-updates-without-the-repo.typ"),
)

== AS-IS

The Open Bootloader accepts unsigned application updates, and the release
path planned in `ship-firmware-updates-without-the-repo` sends casual users
to download an image and flash it with no integrity step. A tampered or
truncated download would be written.


== TO-BE

A release publishes a sha256 (and ideally a signature) for the firmware
image, the documented flash command checks it before writing, and a mismatch
aborts. The repository records how to verify.


== Plan

+ Decide hash versus signature; a published sha256 with a documented
  `sha256sum -c` is the minimum.
+ Attach the hash to the release assets or notes and put the check in the
  flashing instructions.
+ If signing is chosen, confirm the bootloader accepts only signed packages
  and wire the key into the release build.
+ Dry-run: flip one byte of the image and confirm the documented check fails.


== Acceptance

+ The release page carries a hash a user can check without the repository.
+ The documented command refuses a modified image.
+ The check is part of the release process, not a manual afterthought.


== Non-goals

- Authenticated OTA or key management beyond a release key.


== Files

- .github/workflows/release.yml
- docs/firmware.md
- docs/development.md
- README.md


== Risks

- A signature scheme may require a different bootloader; the hash alone is
  the fallback if so.

