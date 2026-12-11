package us.lassul.zscompanion

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

/**
 * Runtime permissions the app asks for: Bluetooth scan/connect, location
 * (GPS speed gates the car queries), notifications.
 */
fun neededPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 31) {
        add(Manifest.permission.BLUETOOTH_SCAN)
        add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    add(Manifest.permission.ACCESS_FINE_LOCATION)
    add(Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

fun Context.missingPermissions(): List<String> =
    neededPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

/** The service needs BLUETOOTH_CONNECT (also for its connectedDevice type). */
fun Context.canConnect(): Boolean =
    Build.VERSION.SDK_INT < 31 ||
        checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
