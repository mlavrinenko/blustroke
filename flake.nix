{
  inputs = {
    flake-utils.url = "github:numtide/flake-utils";
    qahq.url = "github:mlavrinenko/qahq";
    naersk = {
      url = "github:nix-community/naersk";
      inputs.nixpkgs.follows = "nixpkgs";
    };
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
# nixpkgs' rustc ships `rust-std` only for a tiny target set (wasm, bpf, host)
# and no `thumbv7em-none-eabi`, so a bare `rustc --target` fails with E0463
# "can't find crate for `core`". rust-overlay is the rustup-style provider
    rust-overlay = {
      url = "github:oxalica/rust-overlay";
      inputs.nixpkgs.follows = "nixpkgs";
    };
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

        rustToolchain = pkgs.rust-bin.stable."1.97.1".default.override {
          targets = [ "thumbv7em-none-eabi" ];
          extensions = [ "clippy" "rustfmt" ];
        };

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

        llvm = pkgs.llvmPackages_21.llvm;

        valeStyles = pkgs.callPackage ./nix/vale-styles.nix {
          inherit vale-ai-tells vale-google vale-microsoft vale-write-good;
          local = ./.config/vale/local;
        };

      in
      {
        packages.default = naersk'.buildPackage {
          src = ./.;
        };

        packages.nrfdfu = nrfdfu;

        packages.androidSdk = androidSdk.androidsdk;

        devShells.default = pkgs.mkShell {
          nativeBuildInputs = [
            rustToolchain
            nrfdfu
            qahq.packages.${system}.cargo-crap
            qahq.packages.${system}.ejectest
            qahq.packages.${system}.jscpd
            qahq.packages.${system}.linecop
            qahq.packages.${system}.outdatty
            qahq.packages.${system}.mmz
          ] ++ (with pkgs; [
            cargo-llvm-cov
            cargo-machete
            cargo-mutants
            cargo-deny
            cargo-nextest
            cargo-outdated
            worktrunk
            jq
            gitleaks
            just
            unzip
            libxkbcommon
            (python3.withPackages (ps: [
              ps.pillow
              ps.sentencepiece
            ]))
            ktlint
            detekt
            vale
            nixd
            rust-analyzer
            dbus
            pkg-config
          ]) ++ [
            androidPkgs.jdk17
            androidPkgs.gradle_9
            androidPkgs.android-tools
            androidSdk.androidsdk
            androidEmulator.androidsdk
          ];
          JAVA_HOME = androidPkgs.jdk17.home;
          ANDROID_HOME = androidHome;
          ANDROID_SDK_ROOT = androidHome;
          GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${androidHome}/build-tools/36.0.0/aapt2";
          shellHook = ''
            export LLVM_COV=${llvm}/bin/llvm-cov
            export LLVM_PROFDATA=${llvm}/bin/llvm-profdata
            # `nrf-sdc-sys`/`nrf-mpsl-sys` run bindgen through libclang; the `.lib`
            # output is referenced directly, since nativeBuildInputs would drag in
            # clang's `dev` output. Same LLVM major as `llvm` above.
            export LIBCLANG_PATH=${pkgs.llvmPackages_21.libclang.lib}/lib
            # Wire the tracked pre-commit hook on every shell entry, so a fresh
            # clone's first `nix develop` installs it; quiet, since log noise would
            # print on every shell a contributor opens.
            just install-hooks > /dev/null 2>&1
            # State that costs more than a minute to recreate lives in the primary
            # checkout's gitignored var/state, never in a worktree: `just land` removes
            # it, and an AVD, a keystore or a 2.7 GB NDK cache must not go with it.
            androidRepo=$(git rev-parse --show-toplevel 2>/dev/null || echo "$PWD")
            androidPrimary=$(dirname "$(git rev-parse --path-format=absolute --git-common-dir 2>/dev/null || echo "$androidRepo/.git")")
            export BLUSTROKE_STATE="$androidPrimary/var/state"
            export GRADLE_USER_HOME="$BLUSTROKE_STATE/gradle"
            export ANDROID_USER_HOME="$BLUSTROKE_STATE/android"
            export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
            # The debug certificate is an identity, not build state: a key the phone
            # has never seen trips Huawei's AppGuard and fails with
            # INSTALL_FAILED_UPDATE_INCOMPATIBLE, so carry the old keystore over once.
            if [ ! -f "$ANDROID_USER_HOME/debug.keystore" ] && [ -f "$androidPrimary/android/.android/debug.keystore" ]; then
                mkdir -p "$ANDROID_USER_HOME"
                cp "$androidPrimary/android/.android/debug.keystore" "$ANDROID_USER_HOME/debug.keystore"
            fi
            # Where `just android screens` finds the emulator and its system image;
            # ANDROID_HOME stays on the app SDK so Gradle keeps compiling against
            # platform 36, and the AVD and screenshots stay under var/.
            export ANDROID_EMULATOR_HOME=${androidEmulatorHome}
            # cmdline-tools resolve their SDK from their own install path, so the
            # emulator SDK's bin must win or avdmanager refuses the system image;
            # fronting the whole bin also keeps `emulator` and its `adb` at one version.
            export PATH="${androidEmulator.androidsdk}/bin:$PATH"
            # Vale reads its style from `target/vale/styles`, the path
            # `.config/vale-ui.ini` names; relinking on every shell entry carries a
            # rule edit in `.config/vale/local/` into the next run.
            mkdir -p target/vale
            ln -sfn ${valeStyles} target/vale/styles
          '';
        };
      }
    );
}
