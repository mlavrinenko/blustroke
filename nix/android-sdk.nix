# The Android SDK and emulator package sets shared by the package output and
# the dev shell.
{ nixpkgs, system }:
let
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
in
{
  inherit androidPkgs androidSdk androidEmulator;
  androidHome = "${androidSdk.androidsdk}/libexec/android-sdk";
  androidEmulatorHome = "${androidEmulator.androidsdk}/libexec/android-sdk";
}
