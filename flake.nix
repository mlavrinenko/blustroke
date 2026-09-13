{
  inputs = {
    flake-utils.url = "github:numtide/flake-utils";
    qahq.url = "github:mlavrinenko/qahq";
    # Memoized command runner, taken direct rather than through qahq: the
    # `tags:` this project's .mmz/config.yaml uses need mmz >= 0.5.0, and
    # qahq's own pin lags. Drop this input and use `qahq.packages.*.mmz` once
    # qahq ships >= 0.5.0.
    mmz.url = "github:mlavrinenko/mmz";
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
  };

  outputs =
    {
      qahq,
      flake-utils,
      mmz,
      naersk,
      nixpkgs,
      rust-overlay,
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

        # The pinned host-layout check: a headless NixOS guest carrying
        # libxkbcommon and xkeyboard-config, and nothing else that matters. The
        # guest checker creates a uhid keyboard with the dongle's own
        # boot-protocol report descriptor, replays the vectors in
        # scripts/layout-vm-vectors.tsv, and asserts what each layout composes
        # (scripts/layout-vm-check.py). No dongle, no display server and no
        # host-layout state enter the check, so it runs anywhere; the VM boot
        # is why it is a `checks` output (`just layout-vm`), never `just check`.
        layoutVm = pkgs.testers.runNixOSTest {
          name = "blustroke-layout-vm";
          # The testScript below is six static lines. nixpkgs' default `ty` +
          # `ruff` checks over it would drag two Rust toolchains into the test
          # closure for no signal; skip them so the build stays a VM build.
          skipLint = true;
          skipTypeCheck = true;
          nodes.machine =
            { pkgs, ... }:
            {
              # uhid is a module in the stock kernel; the checker needs
              # /dev/uhid, and the uhid keyboard is the guest's only input.
              boot.kernelModules = [ "uhid" ];
              environment.systemPackages = [
                (pkgs.writeShellApplication {
                  name = "blustroke-layout-check";
                  runtimeInputs = [
                    pkgs.python3
                    pkgs.libxkbcommon
                  ];
                  text = ''
                    exec python3 ${./scripts/layout-vm-check.py} "$@"
                  '';
                })
              ];
              environment.etc."blustroke/layout-vectors.tsv".source =
                ./scripts/layout-vm-vectors.tsv;
            };
          testScript = ''
            start_all()
            machine.wait_for_unit("multi-user.target")
            report = machine.succeed(
                "blustroke-layout-check /etc/blustroke/layout-vectors.tsv"
            )
            print(report)
          '';
        };
      in
      {
        # For `nix build` & `nix run`:
        packages.default = naersk'.buildPackage {
          src = ./.;
        };

        # `just layout-vm` builds and runs this. It boots a VM, so it stays
        # out of `just check` (and out of CI, which runs the gate); `nix flake
        # check` is the only other path that would build it, by hand.
        checks.layout-vm = layoutVm;

        # `nix build .#nrfdfu` for an isolated build; the dev shell has it on
        # PATH for `just flash`.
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
            mmz.packages.${system}.default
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
            # `just count-tests` parses nextest's JSON listing with jq.
            jq
            # Secret scanning for `just secrets-check` (working tree, a gate)
            # and `just secrets-history` (whole history, a one-off audit).
            # Gitleaks is fully local — regex plus entropy, no network and no
            # telemetry — so a finding never leaves the host, unlike verifiers
            # that call provider APIs. Its default ruleset is used as-is.
            gitleaks
            just
            # The Kotlin linters. ktlint and detekt carry their own headless
            # JRE (one shared closure), so the Rust shell keeps no Android SDK
            # while `just check`'s Kotlin lint arm stays buildable in CI.
            # Formatting is `just fmt-kotlin`.
            ktlint
            detekt
            nixd
            rust-analyzer
            # btleplug's Linux backend (bluez-async) links libdbus through
            # libdbus-sys, whose build script needs pkg-config and the
            # libdbus-1 headers. Both come from these two; the host CLI and
            # CI share this shell, so neither needs a system install.
            dbus
            pkg-config
          ]) ++ [
            # The Android app toolchain, in the default shell so `just
            # android-*` and adb run bare. JDK and Gradle come from the same
            # `androidPkgs` import, and the SDK is the composed minimal one.
            androidPkgs.jdk17
            androidPkgs.gradle_9
            androidPkgs.android-tools
            androidSdk.androidsdk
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
            # Keep Gradle and the SDK's per-user state inside the checkout
            # (both gitignored) instead of $HOME, so a build is reproducible
            # per-clone and leaves no host-wide residue.
            androidRepo=$(git rev-parse --show-toplevel 2>/dev/null || echo "$PWD")
            export GRADLE_USER_HOME="$androidRepo/android/.gradle"
            export ANDROID_USER_HOME="$androidRepo/android/.android"
          '';
        };
      }
    );
}
