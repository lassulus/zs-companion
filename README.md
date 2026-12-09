# zs-companion

Companion app for an MG ZS EV (2022, Mk2 facelift) running on an Android
CarPlay/Android-Auto "AI box" (LAMTTO RC31, Android 13, arm64, 1280x720).

## Build

The dev shell from `flake.nix` provides the Android SDK (nixpkgs `androidenv`)
and the JDK. On NixOS the aapt2 Gradle downloads from Maven does not start
("AAPT2 Daemon startup failed"), so point Gradle at the SDK's aapt2 (the dev
shell exports its path as `$AAPT2`):

    nix develop -c sh -c './gradlew assembleDebug testDebugUnitTest \
      -Pandroid.aapt2FromMavenOverride=$ANDROID_HOME/build-tools/37.0.0/aapt2'

The APK is `app/build/outputs/apk/debug/app-debug.apk`.
