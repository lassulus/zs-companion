{
  description = "zs-companion: MG ZS EV companion app for an Android AI box";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs =
    { self, nixpkgs }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config = {
          # The Android SDK is unfree; NIXPKGS_ACCEPT_ANDROID_SDK_LICENSE=1 is
          # not read by pure flake evaluation, so accept it here.
          android_sdk.accept_license = true;
          allowUnfree = true;
        };
      };
      # Keep in sync with app/build.gradle.kts (compileSdk) and AGP's build-tools.
      buildToolsVersion = "37.0.0";
      android = pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37.0" ];
        buildToolsVersions = [ buildToolsVersion ];
        includeEmulator = false;
        includeSystemImages = false;
        includeSources = false;
        includeNDK = false;
      };
      sdk = "${android.androidsdk}/libexec/android-sdk";
    in
    {
      devShells.${system}.default = pkgs.mkShell {
        packages = [
          android.androidsdk
          pkgs.jdk21
        ];
        ANDROID_HOME = sdk;
        ANDROID_SDK_ROOT = sdk;
        JAVA_HOME = pkgs.jdk21.home;
        # Build with -Pandroid.aapt2FromMavenOverride=$AAPT2: the aapt2 Gradle
        # downloads from Maven is dynamically linked and does not start on NixOS.
        AAPT2 = "${sdk}/build-tools/${buildToolsVersion}/aapt2";
      };
    };
}
