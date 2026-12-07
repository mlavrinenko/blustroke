{
  inputs = {
    flake-utils.url = "github:numtide/flake-utils";
    qahq.url = "github:mlavrinenko/qahq";
    naersk = {
      url = "github:nix-community/naersk";
      inputs.nixpkgs.follows = "nixpkgs";
    };
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    # nixpkgs' rustc ships `rust-std` only for a tiny target set (wasm, bpf,
    # host) and no `thumbv7em-none-eabi`, so a bare `rustc --target` fails with
    # E0463 "can't find crate for `core`". rust-overlay is the rustup-style
    # provider that adds the embedded target's `rust-std` hermetically, instead
    # of relying on the host's `rustup target add` (non-reproducible).
    rust-overlay = {
      url = "github:oxalica/rust-overlay";
      inputs.nixpkgs.follows = "nixpkgs";
    };
    # Vale's prose rules, pinned by tag. `nix/vale-styles.nix` builds the style
    # from these revisions, so a rule change is a flake.lock diff and never a
    # silent edit to what `just android labels-check` enforces.
    vale-ai-tells = {
      url = "github:tbhb/vale-ai-tells/v1.37.0";
      flake = false;
    };
    vale-google = {
      url = "github:vale-cli/Google/v0.7.2";
      flake = false;
    };
    vale-microsoft = {
      url = "github:vale-cli/Microsoft/v0.15.2";
      flake = false;
    };
    vale-write-good = {
      url = "github:vale-cli/write-good/v0.4.1";
      flake = false;
    };
  };

  outputs =
    {
      qahq,
      flake-utils,
      naersk,
      nixpkgs,
      rust-overlay,
      vale-ai-tells,
      vale-google,
      vale-microsoft,
      vale-write-good,
      ...
    }:
    flake-utils.lib.eachDefaultSystem (
      system:
      let
        pkgs = (import nixpkgs) {
          inherit system;
          overlays = [ (import rust-overlay) ];
        };

        # A second import for the unfree Android SDK. `allowUnfree` lives here
        # so the main `pkgs` (and the Rust host build) stays free; Compose
        # exactly the platform and build-tools the app pins:
        # `androidenv.androidPkgs` (the default) drags in the emulator, NDK,
        # CMake and five platforms.
        androidPkgs = import nixpkgs {
          inherit system;
          config = {
            allowUnfree = true;
            android_sdk.accept_license = true;
          };
        };
        androidSdk = androidPkgs.androidenv.composeAndroidPackages {
          buildToolsVersions = [ "36.0.0" ];
          platformVersions = [ "36" ];
          includeEmulator = false;
          includeSystemImages = false;
          includeNDK = false;
          includeCmake = false;
          includeSources = false;
        };
        androidHome = "${androidSdk.androidsdk}/libexec/android-sdk";

        # The emulator's own SDK, a second compose on purpose: the app's SDK
        # above stays compile-only (build-tools 36 + platform 36), while this
        # one carries the headless emulator and exactly one x86_64 system image
        # for `just android screens`. The guest is API 35 — one release behind
        # the app's 36 target, so the loop renders on a platform real phones
        # still run and no second image is pulled just to match compileSdk.
        # `abiVersions` selects only the system-image ABI; the emulator runs an
        # x86_64 guest under KVM, so an arm64 image could never boot here.
        androidEmulator = androidPkgs.androidenv.composeAndroidPackages {
          buildToolsVersions = [ ];
          platformVersions = [ "35" ];
          includeEmulator = true;
          includeSystemImages = true;
          systemImageTypes = [ "google_apis" ];
          abiVersions = [ "x86_64" ];
          includeNDK = false;
          includeCmake = false;
          includeSources = false;
        };
        androidEmulatorHome = "${androidEmulator.androidsdk}/libexec/android-sdk";

        # Pin the same rustc nixpkgs ships (1.97.1) so the LLVM major still
        # matches the standalone LLVM below, and add the embedded target's
        # `rust-std`. The `default` profile covers rustc/cargo/rust-std; clippy
        # and rustfmt are extensions because `default` does not include them.
        rustToolchain = pkgs.rust-bin.stable."1.97.1".default.override {
          targets = [ "thumbv7em-none-eabi" ];
          extensions = [ "clippy" "rustfmt" ];
        };

        # Flash tool for the nRF52840 Open Bootloader, built from source at a
        # pinned commit rather than crates.io (the published crate is binary
        # only) or nrfutil (unfree, and its closure pulls SEGGER's proprietary
        # J-Link). `buildRustPackage` reads the vendored lockfile, so there is
        # no vendor hash to maintain.
        nrfdfu = pkgs.rustPlatform.buildRustPackage rec {
          pname = "nrfdfu";
          version = "0.2.1";
          src = pkgs.fetchFromGitHub {
            owner = "knurling-rs";
            repo = "nrfdfu-rs";
            rev = "8a8e0adda6b0f44cf1ba9aee62c62a67df335137";
            hash = "sha256-ZD5KaPdM6V+QlDu/vqeC4LRsQbqI8UIM8NUuP1Zppnc=";
          };
          cargoLock.lockFile = "${src}/Cargo.lock";
        };

        naersk' = pkgs.callPackage naersk { };

        # nixpkgs' rustc ships no `llvm-tools-preview` component, so
        # cargo-llvm-cov cannot find llvm-cov/llvm-profdata in the sysroot.
        # Point it at a standalone LLVM of the SAME major as rustc's — a
        # mismatched llvm-profdata rejects the profraw format.
        llvm = pkgs.llvmPackages_21.llvm;

        # The Vale style the UI-label gate reads: the pinned upstream rules
        # with their levels stripped, plus the repo's own rules and vocabulary
        # from `.config/vale/local/`. The dev shell links it at
        # `target/vale/styles`, the path `.config/vale-ui.ini` names.
        valeStyles = pkgs.callPackage ./nix/vale-styles.nix {
          inherit vale-ai-tells vale-google vale-microsoft vale-write-good;
          local = ./.config/vale/local;
        };

      in
      {
        # For `nix build` & `nix run`:
        packages.default = naersk'.buildPackage {
          src = ./.;
        };

        # `nix build .#nrfdfu` for an isolated build; the dev shell has it on
        # PATH for `just fw flash`.
        packages.nrfdfu = nrfdfu;

        # Expose the Android SDK as a root, so `nix-collect-garbage` cannot
        # drop the realized (multi-hundred-MB) closure out from under a build.
        packages.androidSdk = androidSdk.androidsdk;

        # For `nix develop`:
        devShells.default = pkgs.mkShell {
          # RUSTC_WRAPPER comes from the host session (e.g. a system-wide build
          # cache like kache); the dev shell inherits it and it never reaches the
          # `nix build` sandbox. No wrapper pinned here.
          nativeBuildInputs = [
            rustToolchain
            nrfdfu
            qahq.packages.${system}.cargo-crap
            qahq.packages.${system}.ejectest
            qahq.packages.${system}.jscpd
            qahq.packages.${system}.linecop
            qahq.packages.${system}.outdatty
            # Memoized command runner. Every arm of `just check` runs as
            # `mmz just <subgate>`, so an arm whose declared inputs are
            # unchanged since it last passed is skipped. Rules and their input
            # scopes live in .mmz/config.yaml; `mmz --is-fresh --tag gate`
            # asserts a prior pass without running anything.
            qahq.packages.${system}.mmz
          ] ++ (with pkgs; [
            cargo-llvm-cov
            cargo-machete
            cargo-mutants
            cargo-deny
            # The suite runner: `just test` and `just cover` both go through
            # nextest, so the gate and the coverage run share one execution
            # model. `just outdated` stays a dev aid — a new upstream release
            # is not a reason for a gate to go red.
            cargo-nextest
            cargo-outdated
            # `wt` forks and lands worktrees: `just fork` and `just land` run
            # it, and .config/wt.toml holds the hooks it fires.
            worktrunk
            # `just count-tests` parses nextest's JSON listing with jq.
            jq
            # Secret scanning for `just secrets-check` (working tree, a gate)
            # and `just secrets-history` (whole history, a one-off audit).
            # Gitleaks is fully local — regex plus entropy, no network and no
            # telemetry — so a finding never leaves the host, unlike verifiers
            # that call provider APIs. Its default ruleset is used as-is.
            gitleaks
            just
            # `just android separator-native` extracts the pinned NDK zip;
            # Info-ZIP restores the toolchain's symlinks and mode bits, which
            # python3's zipfile -e does not.
            unzip
            # `just layouts` reads xkeyboard-config through xkbcli and loads
            # libxkbcommon for the keysym-to-Unicode table; python3 runs the
            # generator. The sentencepiece module drives
            # `just android hotwords-vocab`, which re-exports the committed
            # bpe.vocab assets from the models' pinned bpe.model. Pillow opens,
            # crops and zooms the review PNGs (`just android screens`, adb
            # screencap), so pixel checks need no host image tool. Pinned here,
            # both generated assets are reproducible and offline.
            libxkbcommon
            (python3.withPackages (ps: [
              ps.pillow
              ps.sentencepiece
            ]))
            # The Kotlin linters. ktlint and detekt carry their own headless
            # JRE (one shared closure), so the Rust shell keeps no Android SDK
            # while `just check`'s Kotlin lint arm stays buildable in CI.
            # Formatting is `just android fmt`.
            ktlint
            detekt
            # The prose linter for the app's user-visible text. Its style is
            # the pinned build above, linked into `target/vale/styles` by the
            # shell hook; `.config/vale-ui.ini` names that path.
            vale
            nixd
            rust-analyzer
            # btleplug's Linux backend (bluez-async) links libdbus through
            # libdbus-sys, whose build script needs pkg-config and the
            # libdbus-1 headers. Both come from these two; the host CLI and
            # CI share this shell, so neither needs a system install.
            dbus
            pkg-config
          ]) ++ [
            # The Android app toolchain, in the default shell so `just android`
            # subcommands and adb run bare. JDK and Gradle come from the same
            # `androidPkgs` import, and the SDK is the composed minimal one.
            androidPkgs.jdk17
            androidPkgs.gradle_9
            androidPkgs.android-tools
            androidSdk.androidsdk
            # Emulator and system image, in a separate SDK root the recipe
            # points its own commands at. Gradle keeps ANDROID_HOME above.
            androidEmulator.androidsdk
          ];
          # The `aapt2FromMavenOverride` is load-bearing on NixOS: AGP downloads
          # a glibc-linked aapt2 from Google Maven that cannot exec here, so
          # point it at the build-tools binary the SDK already ships.
          JAVA_HOME = androidPkgs.jdk17.home;
          ANDROID_HOME = androidHome;
          ANDROID_SDK_ROOT = androidHome;
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${androidHome}/build-tools/36.0.0/aapt2";
          shellHook = ''
            export LLVM_COV=${llvm}/bin/llvm-cov
            export LLVM_PROFDATA=${llvm}/bin/llvm-profdata
            # `nrf-sdc-sys`/`nrf-mpsl-sys` run bindgen at build time, and
            # bindgen parses through libclang (no clang binary involved). The
            # `.lib` output is referenced directly rather than listed in
            # nativeBuildInputs: stdenv would drag in clang's `dev` output,
            # which means building clang. Same LLVM major as `llvm` above.
            export LIBCLANG_PATH=${pkgs.llvmPackages_21.libclang.lib}/lib
            # Wire the tracked pre-commit hook (.githooks/) on every shell
            # entry, so a fresh clone's first `nix develop` installs it and
            # a hooksPath edit is picked up live. Quiet: log noise would
            # print on every shell a contributor opens.
            just install-hooks > /dev/null 2>&1
            # State that costs more than a minute to recreate lives in the
            # primary checkout's gitignored var/state, never in a worktree:
            # `just land` removes a worktree, and an AVD, a keystore or a
            # 2.7 GB NDK cache must not go with it. `--git-common-dir` is the
            # primary's .git from any worktree, so its parent is the one
            # directory that outlives them all. Build output stays local.
            androidRepo=$(git rev-parse --show-toplevel 2>/dev/null || echo "$PWD")
            androidPrimary=$(dirname "$(git rev-parse --path-format=absolute --git-common-dir 2>/dev/null || echo "$androidRepo/.git")")
            export BLUSTROKE_STATE="$androidPrimary/var/state"
            export GRADLE_USER_HOME="$BLUSTROKE_STATE/gradle"
            export ANDROID_USER_HOME="$BLUSTROKE_STATE/android"
            export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
            # The debug certificate is an identity, not build state: an APK
            # signed by a key the phone has never seen trips Huawei's AppGuard
            # and then fails with INSTALL_FAILED_UPDATE_INCOMPATIBLE. Carry the
            # pre-shared-home keystore over once, so the app already installed
            # keeps updating.
            if [ ! -f "$ANDROID_USER_HOME/debug.keystore" ] && [ -f "$androidPrimary/android/.android/debug.keystore" ]; then
                mkdir -p "$ANDROID_USER_HOME"
                cp "$androidPrimary/android/.android/debug.keystore" "$ANDROID_USER_HOME/debug.keystore"
            fi
            # Where `just android screens` finds the emulator binary and its
            # system image. ANDROID_HOME stays on the app SDK so Gradle keeps
            # compiling against platform 36; the script points the SDK tools
            # it calls at this root instead, and keeps the AVD and the
            # screenshots under the checkout's gitignored var/.
            export ANDROID_EMULATOR_HOME=${androidEmulatorHome}
            # cmdline-tools resolve their SDK from their own install path, not
            # from ANDROID_HOME, so the emulator SDK's bin must win or
            # avdmanager only ever sees the app SDK and refuses the system
            # image path. Fronting the whole bin also keeps `emulator` and
            # its `adb` at one version.
            export PATH="${androidEmulator.androidsdk}/bin:$PATH"
            # Vale reads its style from `target/vale/styles`, the path
            # `.config/vale-ui.ini` names. Relinking on every shell entry is
            # what carries a rule edit in `.config/vale/local/` into the next
            # run; `just android labels-check` fails on a stale link rather
            # than linting the old rules.
            mkdir -p target/vale
            ln -sfn ${valeStyles} target/vale/styles
          '';
        };
      }
    );
}
