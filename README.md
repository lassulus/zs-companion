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

Start the app once from the launcher: it asks for the Bluetooth, location
(and notification) permissions and starts the foreground service, which also
starts at boot. Set its location permission to "Allow all the time" (the
service runs in the background), e.g. `adb shell pm grant us.lassul.zscompanion
android.permission.ACCESS_BACKGROUND_LOCATION`. In Settings, tap the adapter
field to scan and pick the OBD adapter (e.g. `IOS-Vlink`), and enter the MQTT
broker.

The service reads the 12 V supply at the adapter (`ATRV`) every
*voltage poll interval* (default 2 s). It polls the car, every *PID poll
interval* (default 10 s), only while the 12 V is at or above the threshold
(default 13.0 V) AND the device's GPS speed is at least the minimum speed
(default 7 km/h), with a fresh check right before each request. Any request
to a locked car sets off its alarm (also while charging, also battery-only
requests), and the 12 V cannot tell locked from driving, so only a moving
car is asked; otherwise nothing but `ATRV` is sent. No GPS, no permission or
no fix means no requests. So there are no battery values while parked or
charging; the last values from the drive stay published.

Optionally, when a drive ends (the car moved, then stands still with the
12 V below *car off* (default 12.5 V) or the adapter gone) within *home
radius* (default 150 m) of *home location*, the service opens *app to open
after a drive* (a package name, e.g. the ride log). Starting it from the
background needs "display over other apps":
`adb shell appops set us.lassul.zscompanion SYSTEM_ALERT_WINDOW allow`.

Wireless Android Auto on head units whose AA receiver advertises the client
WiFi address (it dies when the car leaves that WiFi): with *client WiFi off
at boot* set to N minutes, the service switches the client WiFi off right
after boot (= car start) and back on once AA is connected, the 12 V is
below *car off*, or the car stood still for N minutes. AA then connects via
the hotspot and survives. Apps cannot switch WiFi, so this runs `svc wifi`
through the device's own adbd on `localhost:5555`: ADB over TCP must be on,
and the app's ADB key must be accepted once ("Always allow" prompt on
screen at the first try). The polled
values are in `app/src/main/kotlin/us/lassul/zscompanion/obd/Pids.kt`.

## MQTT

With topic prefix `zs-companion` (configurable; letters, digits, `_`, `-`):

- `zs-companion/<sensor>/state`: `adapter_voltage`, `soc`, `pack_voltage`,
  `pack_current` (positive = charging), `pack_temperature`, `soh`, `range`,
  `odometer`, `odometer_raw` (hex), `power` (kW).
- `zs-companion/availability`: `online`, `offline` (retained, last will).
- `homeassistant/sensor/zs-companion/<sensor>/config`: retained Home
  Assistant discovery, one device "MG ZS EV". The node_id is the topic
  prefix.

So a broker ACL allowing the app's user to write `<prefix>/#` and
`homeassistant/+/<prefix>/#` covers every topic. Values are dropped while
the broker is unreachable.

## Odometer for other apps

The latest odometer reading is readable by any app on the device, without
a permission, from the content provider
`content://us.lassul.zscompanion.odometer`: one row with the columns `km`
(integer) and `read_at` (epoch milliseconds), or no row while the service
has not read the odometer since it started. It is read-only.

## Debugging

    adb logcat -s ZsCompanion

## Releases

Pushing a tag `v<versionName>` (see `app/build.gradle.kts`; bump
`versionCode` too) runs `.github/workflows/release.yml`: it builds and tests
the release APK, signs it and attaches `zs-companion-<version>.apk` to a
GitHub release, which [Obtainium](https://github.com/ImranR98/Obtainium) can
track with the repository URL.

Repository secrets:

- `ANDROID_KEYSTORE_B64`: the keystore (JKS or PKCS12), base64-encoded
  (`base64 -w0 release.jks`).
- `ANDROID_KEYSTORE_PASSWORD`: its password, also used for the key.
- `ANDROID_KEY_ALIAS`: the key alias.

The keystore never goes into the repository.
