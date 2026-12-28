# The dev shell. The root flake's `dev` partition loads this module with the
# inputs of nix/dev/flake.nix beside its own, so none of those inputs reach
# the root flake.lock.
{ inputs, ... }:
{
  perSystem =
    { pkgs, system, ... }:
    let
      pkgsWithRust = (import inputs.nixpkgs) {
        inherit system;
        overlays = [ (import inputs.rust-overlay) ];
      };

      android = import ../android-sdk.nix {
        inherit (inputs) nixpkgs;
        inherit system;
      };
      inherit (android)
        androidPkgs
        androidSdk
        androidEmulator
        androidHome
        androidEmulatorHome
        ;

      rustToolchain = pkgsWithRust.rust-bin.stable."1.97.1".default.override {
        targets = [ "thumbv7em-none-eabi" "aarch64-linux-android" "x86_64-linux-android" ];
        extensions = [ "clippy" "rustfmt" ];
      };

      nrfdfu = pkgsWithRust.rustPlatform.buildRustPackage rec {
        pname = "nrfdfu";
        version = "0.2.1";
        src = pkgsWithRust.fetchFromGitHub {
          owner = "knurling-rs";
          repo = "nrfdfu-rs";
          rev = "8a8e0adda6b0f44cf1ba9aee62c62a67df335137";
          hash = "sha256-ZD5KaPdM6V+QlDu/vqeC4LRsQbqI8UIM8NUuP1Zppnc=";
        };
        cargoLock.lockFile = "${src}/Cargo.lock";
      };

      llvm = pkgsWithRust.llvmPackages_21.llvm;

      valeStyles = pkgsWithRust.callPackage ../vale-styles.nix {
        inherit (inputs) vale-ai-tells vale-google vale-microsoft vale-write-good;
        local = ../../.config/vale/local;
      };
    in
    {
      # For `nix develop`:
      devShells.default = pkgsWithRust.mkShell {
        nativeBuildInputs =
          # cargo-crap-nix publishes no x86_64-darwin package yet.
          pkgsWithRust.lib.optionals (builtins.hasAttr system inputs.cargo-crap-nix.packages) [
            inputs.cargo-crap-nix.packages.${system}.default
          ]
          ++ [
            rustToolchain
            inputs.ejectest.packages.${system}.default
            inputs.jscpd.packages.${system}.default
            inputs.linecop.packages.${system}.default
            inputs.outdatty.packages.${system}.default
            inputs.mmz.packages.${system}.default
          ]
          ++ (with pkgsWithRust; [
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
        # The source release carries these files, so it needs no source fetches.
        BLUSTROKE_ANDROID_VENDOR =
          if builtins.pathExists ../../android/third_party/tinyasr then
            ../../android/third_party
          else
            pkgsWithRust.callPackage ./android-vendor.nix { inherit (inputs) sherpa-onnx; };
        BLUSTROKE_SHERPA_ANDROID = inputs.sherpa-android.outPath;
        JAVA_HOME = androidPkgs.jdk17.home;
        ANDROID_HOME = androidHome;
        ANDROID_SDK_ROOT = androidHome;
        GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${androidHome}/build-tools/36.0.0/aapt2";
        shellHook = ''
          export LLVM_COV=${llvm}/bin/llvm-cov
          export LLVM_PROFDATA=${llvm}/bin/llvm-profdata
          # Nordic bindgen needs Clang's freestanding stdint.h, not the host
          # libc headers discovered through Ubuntu's system clang.
          export LIBCLANG_PATH=${pkgs.llvmPackages_21.libclang.lib}/lib
          export BINDGEN_EXTRA_CLANG_ARGS_thumbv7em_none_eabi="-ffreestanding -isystem $LIBCLANG_PATH/clang/21/include"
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
    };
}
