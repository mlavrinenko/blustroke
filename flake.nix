{
  # Only what packages.default, packages.nrfdfu and packages.androidSdk build
  # from. The dev shell's inputs sit in nix/dev/flake.nix, so a flake that
  # takes blustroke as an input locks these and nothing else.
  inputs = {
    flake-parts = {
      url = "github:hercules-ci/flake-parts";
      inputs.nixpkgs-lib.follows = "nixpkgs";
    };
    naersk = {
      url = "github:nix-community/naersk";
      inputs.nixpkgs.follows = "nixpkgs";
    };
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
  };

  outputs =
    inputs@{ flake-parts, ... }:
    flake-parts.lib.mkFlake { inherit inputs; } {
      imports = [ flake-parts.flakeModules.partitions ];

      systems = [
        "aarch64-darwin"
        "aarch64-linux"
        "x86_64-darwin"
        "x86_64-linux"
      ];

      # `nix develop` loads the dev partition, and with it nix/dev's inputs;
      # `nix build` and `nix run` never do.
      partitionedAttrs.devShells = "dev";
      partitions.dev = {
        extraInputsFlake = ./nix/dev;
        module = ./nix/dev/shell.nix;
      };

      perSystem =
        { pkgs, system, ... }:
        let
          naersk' = pkgs.callPackage inputs.naersk { };
          android = import ./nix/android-sdk.nix {
            inherit (inputs) nixpkgs;
            inherit system;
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
        in
        {
          packages.default = naersk'.buildPackage {
            src = ./.;
          };

          packages.nrfdfu = nrfdfu;

          packages.androidSdk = android.androidSdk.androidsdk;
        };
    };
}
