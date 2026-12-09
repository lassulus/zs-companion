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

## Use

Start the app once from the launcher: it asks for the Bluetooth (and
notification) permissions and starts the foreground service, which also
starts at boot. In Settings, tap the adapter field to scan and pick the OBD
adapter (e.g. `IOS-Vlink`), and enter the MQTT broker.

The service reads the 12 V supply at the adapter (`ATRV`) every
*voltage poll interval* (default 2 s). Only at or above the threshold
(default 13.0 V: car on or charging) does it poll the car, every *PID poll
interval* (default 10 s), with a fresh `ATRV` right before each request. The
car honks and refuses to lock if anything talks on the CAN bus while it is
being locked, so below the threshold nothing but `ATRV` is sent. The polled
values are in `app/src/main/kotlin/us/lassul/zscompanion/obd/Pids.kt`.

## MQTT

With topic prefix `zs-companion` (configurable):

- `zs-companion/<sensor>/state`: `adapter_voltage`, `soc`, `pack_voltage`,
  `pack_current` (positive = charging), `pack_temperature`, `soh`, `range`,
  `odometer`, `odometer_raw` (hex), `power` (kW).
- `zs-companion/availability`: `online`, `offline` (retained, last will).
- `homeassistant/sensor/zs-companion/<sensor>/config`: retained Home
  Assistant discovery, one device "MG ZS EV".

Values are dropped while the broker is unreachable.

## Debugging

    adb logcat -s ZsCompanion
