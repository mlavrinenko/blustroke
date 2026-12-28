# The dev shell's own inputs. The root flake's `dev` partition reads them
# through flake-parts, so they live in this lock and never in the root one,
# which every flake that takes blustroke as an input copies.
{
  inputs = {
    # Own nixpkgs pin (no follows) so the published cache hits.
    cargo-crap-nix.url = "github:mlavrinenko/cargo-crap-nix";
    # QA tools direct from their own flakes, never through qahq: qahq would
    # pull every tool into the lock, including a copy of the shared stack.
    ejectest = {
      url = "github:mlavrinenko/ejectest/0751574e4083cd6cd4850458956b263e79ec8d86";
      # Used only by ejectest's own dev shell; cut the qahq dependency.
      inputs.qahq.follows = "";
    };
    # Upstream 5.4.3 replaces the qahq-forked jscpd build.
    jscpd = {
      url = "github:kucherenko/jscpd/v5.4.3";
      # Upstream pins an old fenix whose nixpkgs uses the removed
      # stdenv.isLinux; a current fenix keeps the flake evaluating.
      inputs.fenix.url = "github:nix-community/fenix";
    };
    linecop = {
      url = "github:mlavrinenko/linecop/19399806d052c2ee7d0e8fd632e467432ab88631";
      # Docs-site generator, used only by linecop's dev shell.
      inputs.tola.follows = "";
    };
    mmz = {
      url = "github:mlavrinenko/mmz/1cb9d66eca77686c2736371513f3fcc8d6ee066f";
      # Used only by mmz's own dev shell; cut the qahq and tola dependencies.
      inputs.qahq.follows = "";
      inputs.tola.follows = "";
    };
    outdatty = {
      url = "github:mlavrinenko/outdatty/0d54ea93bf3f0bd7f1424c232c749620e3638962";
      # Used only by outdatty's own dev shell; cut the qahq dependency.
      inputs.qahq.follows = "";
    };
    # nixpkgs' rustc ships rust-std only for a tiny target set (wasm, bpf, host)
    # and no thumbv7em-none-eabi, so a bare rustc --target fails with E0463
    # "can't find crate for core". rust-overlay is the rustup-style provider.
    rust-overlay = {
      url = "github:oxalica/rust-overlay/ab777f900c3de943e117eb4814ddff6f645b28ad";
      inputs.nixpkgs.follows = "";
    };
    # Sherpa publishes the JNI libraries and Kotlin API separately at the same tag.
    sherpa-onnx = {
      url = "github:k2-fsa/sherpa-onnx/v2.0.3";
      flake = false;
    };
    sherpa-android = {
      url = "file+https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-v2.0.3-android.tar.bz2";
      flake = false;
    };
    # Vale style inputs; revisions are the root flake's previous pins.
    vale-ai-tells = {
      url = "github:tbhb/vale-ai-tells/dd60c5dc0d5432f71b0113fe2003fb06d069a71f";
      flake = false;
    };
    vale-google = {
      url = "github:vale-cli/Google/a52f66760a243816c8004d3b57399d62100ebf18";
      flake = false;
    };
    vale-microsoft = {
      url = "github:vale-cli/Microsoft/6ea641c159c406a91505170276c8e165b20e3858";
      flake = false;
    };
    vale-write-good = {
      url = "github:vale-cli/write-good/90c06e68dc5b6dddbc06c5961d94ba56a96b60d4";
      flake = false;
    };
  };

  outputs = _: { };
}
