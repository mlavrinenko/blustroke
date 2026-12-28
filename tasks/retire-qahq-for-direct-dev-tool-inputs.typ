#import "@local/mindtape:0.2.0": *

#show: task.with(
  title: "Retire qahq for direct dev tool inputs",
  priority: 5,
  tags: ("tooling", "build"),
  status: done(2026, 12, 18),
)

== AS-IS

The root flake takes `github:mlavrinenko/qahq` for cargo-crap, ejectest,
jscpd, linecop, outdatty and mmz, so the root lock carries the whole QA stack
and every tool waits on a qahq release. Dev-only rust-overlay and Vale inputs
sit in the root lock too, and workflows trust no shared Nix substituter.

== TO-BE

The root flake is a package-only flake-parts flake whose inputs are
flake-parts, naersk and nixpkgs; the dev shell and its inputs live in
`nix/dev/` with a separate `nix/dev/flake.lock`. Tools are direct inputs:
cargo-crap-nix live, upstream jscpd v5.4.3, and ejectest, linecop, mmz and
outdatty pinned to the compatible qahq-locked revisions with legacy qahq and
tola follows cuts. rust-overlay and the four Vale inputs keep their existing
pins in the dev lock. Workflows trust mlavrinenko.cachix.org, and the gate and
outdatty scopes track `nix/dev/**`.

== Plan

+ Replace the root flake with flake-parts plus the dev partition, keeping
  packages.default, packages.nrfdfu and packages.androidSdk; move Android SDK
  construction into a shared `nix/android-sdk.nix`.
+ Add `nix/dev/flake.nix` with direct tool inputs and `nix/dev/shell.nix`
  with the existing shell and guarded cargo-crap-nix package.
+ Re-lock root and dev flakes, preserving naersk and nixpkgs pins, and check
  that neither lock contains qahq.
+ Add the mlavrinenko.cachix.org trust block to every nix-installer-action step,
  add `nix/dev/**` to gates-meta, and refresh `outdatty.lock`.
+ Evaluate the packages and dev shell and run `just check`.

== Acceptance

+ `flake.lock` has no qahq or flake-utils nodes and keeps the existing
  naersk and nixpkgs pins; `nix/dev/flake.lock` holds the pinned tools and
  no qahq node.
+ `nix eval --offline .#packages.x86_64-linux.default.drvPath`,
  `packages.x86_64-linux.nrfdfu.drvPath`,
  `packages.x86_64-linux.androidSdk.drvPath` and the x86_64-linux devShell
  all evaluate, with the package derivations matching before.
+ Every workflow nix-installer step trusts mlavrinenko.cachix.org; no
  publishing workflow or qahq cache read remains.
+ `just check` is green.

== Non-goals

- Publishing workflows or cache-push secrets.
- Changing the Rust, firmware or Android packages beyond where their Android
  SDK helper is constructed.

== Files

- flake.nix, flake.lock, nix/dev/flake.nix, nix/dev/flake.lock, nix/dev/shell.nix, nix/android-sdk.nix
- .github/workflows/ci.yml, .github/workflows/release.yml
- .mmz/config.yaml, outdatty.lock

== Risks

- cargo-crap-nix publishes no x86_64-darwin package, so the dev shell guards
  that input with builtins.hasAttr system.
