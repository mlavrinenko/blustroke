#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Share the Android state across worktrees",
  priority: 2,
  tags: ("tooling", "android"),
  status: done(2026, 12, 6)[emulator-verified; the AVD is shared and the probe runs from it],
  links: related("add-a-pinned-vm-for-host-layout-tests.typ")[the AVD]
    + related("split-the-justfile-into-modules-over-script-backed-recipes.typ")[the scripts],
)

== AS-IS

The dev shell keeps `GRADLE_USER_HOME` and `ANDROID_USER_HOME` inside the
checkout, so a build leaves no host-wide residue. A worktree *is* a checkout,
so everything under those two roots dies with it: the Gradle caches, the NDK
and sherpa tarballs under `android/.cache`, the debug keystore, and the AVD.

That is not hypothetical. The emulator now runs from deleted files: its AVD
lived in `android/.android/avd` inside the `blustroke-gigaam` worktree, and
`just land` removed the worktree. The process keeps working because it still
holds the image open, but the AVD config is gone and the emulator cannot be
restarted. The same class of loss hit the keystore, which is why
`.config/wt.toml` carries a `pre-start` hook that symlinks the primary's copy
into each new worktree — a patch for one instance of the problem.

Two smaller defects share the cause. `scripts/android-push-models.sh` creates
`files/models` with `adb shell mkdir`, which makes it `shell:ext_data_rw` mode
2770; the app is neither the owner nor in that group, so every model reads as
missing until someone runs `chmod` by hand. And no script resolves a device:
every one calls bare `adb`, which fails with `more than one device/emulator`
the moment the phone and the emulator are both attached.

== TO-BE

State is classified by what it costs to recreate, and only build output lives
in a worktree:

| Class | Examples | Home |
| --- | --- | --- |
| Identity | debug keystore, adb key | shared |
| Cache | NDK, sherpa tarballs, Gradle caches, catalog models | shared, content-addressed |
| Device state | AVD userdata | shared |
| Build output | `app/build`, `target/`, `.gradle/daemon` | worktree, disposable |

One root holds the first three: `BLUSTROKE_STATE`, resolved to the primary
checkout's `var/state`. `git rev-parse --path-format=absolute
--git-common-dir` returns the primary's `.git` from any worktree, so its
parent is the one directory `just land` never removes. The flake derives
`GRADLE_USER_HOME`, `ANDROID_USER_HOME` and `ANDROID_AVD_HOME` from it, which
keeps the no-host-residue intent while making the state survive a worktree.

== Plan

+ Export `BLUSTROKE_STATE` from the flake and derive the three roots. Migrate
  the existing keystore into it once, so the app already on the phone keeps
  updating instead of failing `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.
+ Delete the keystore `pre-start` hook: the keystore is shared because the user
  home is shared, so the hook has nothing left to do.
+ Content-address the model cache. The catalog already pins a sha256 per file,
  so `$BLUSTROKE_STATE/models/<sha256>` is the cache and the pin is the key:
  no invalidation logic, no version skew, and a file fetched once is valid in
  every worktree. `android/models/<id>/<name>` becomes a hardlink into it.
+ Move `android/.cache` (NDK, sherpa tarballs, the sherpa checkout) under the
  state root, and point `scripts/android-screens.sh` at it too.
+ Add `scripts/android-device.sh`: `ANDROID_SERIAL` if set, else the single
  attached device, else fail listing them. Sourced, it exports
  `ANDROID_SERIAL` so bare `adb` is already correct; as a CLI it runs
  `adb -s <serial>`, which is what the Justfile recipes use.
+ Fix the push ownership at the source: `chmod` the directories `adb shell
  mkdir` created, since the app is "other" on them.
+ Add `just doctor` and wire it as a `pre-start` hook, so a new worktree is
  born correct. Add a `pre-remove` guard that refuses to remove a worktree
  while an emulator runs from an AVD inside it, and a `post-remove` that
  purges `.git/wt/trash/` entries older than a day.

== Acceptance

+ A fresh `just fork` builds without re-extracting the NDK, and its
  `android/.cache` and `android/.android` stay empty.
+ `just android model <id>` is a cache hit in a second worktree.
+ The emulator survives `just land` of the worktree it was started from.
+ `just android push-models` leaves the app able to read every model, with no
  manual `chmod`.
+ `just doctor` fails when the state root resolves inside a worktree.
+ `just check` and `just fix-check` are green.

== Evidence

On this machine, with the state root at the primary checkout's `var/state`:

| Measure | Before | After |
| --- | --- | --- |
| A fresh worktree on disk | 4.1 GB | 273 MB |
| First build in a fresh worktree | 6m49s | 4.5s (43 tasks from cache) |
| `just android model pyannote-titanet-int8` in a fresh worktree | re-download | 0.5s, hardlinked from the cache |
| `android/.cache` and `android/.android` in a fresh worktree | present | absent |

`just android diarize-probe pyannote-titanet-int8` then ran end to end from
the shared AVD with no manual `chmod`: 85/85 words at cap 8, 41/85 at cap 2.
The APK it installed is signed by the migrated keystore, so the app already on
the device accepts the update.

The `post-remove` trash purge the plan called for was dropped: `wt` already
empties `.git/wt/trash/`, so an `rm -rf` hook would have been blast radius
without a demonstrated need. The `pre-remove` emulator guard stays, because
that failure is silent and unrecoverable.

== Non-goals

- Moving the state to `$HOME`; the no-host-residue intent stands.
- Sharing build output between worktrees; it is disposable by definition.
- Rewriting every `adb` call site; `ANDROID_SERIAL` covers them.

== Files

- flake.nix
- .config/wt.toml
- .just/android.just
- scripts/android-device.sh
- scripts/android-models.sh
- scripts/android-push-models.sh
- scripts/android-sherpa.sh
- scripts/android-separator-native.sh
- scripts/android-hotwords-vocab.sh
- scripts/android-screens.sh
- docs/development.md

== Risks

- A shared Gradle home means two worktrees building at once contend on the
  same caches. Gradle locks them, so the cost is a wait, not corruption.
- The keystore migration must run before the first build in a new shell, or
  the app on the phone rejects the update. The shell hook does it on entry.
- `var/state` is gitignored and unbacked; losing the primary checkout loses
  the caches, which is the same as today but now in one place.
