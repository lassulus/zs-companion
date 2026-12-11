package us.lassul.zscompanion

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dadb.AdbKeyPair
import dadb.Dadb
import java.io.File

/**
 * Keeps wireless Android Auto alive when the car leaves the house WiFi.
 *
 * SpeedPlay (the box's AA receiver) advertises the box's first IPv4, which
 * is the client WiFi's while that is up, so AA dies with the house WiFi.
 * With the client WiFi off while AA connects, AA uses the hotspot address
 * and survives. So at box boot (= car start) the client WiFi goes off, and
 * comes back on once AA is connected, the car is off, or the car stood
 * still for [backAfterMs] (parked or charging without AA). It is never
 * switched off later: the ride log books payments over the house WiFi at
 * the end of the drive.
 *
 * Apps cannot switch WiFi themselves, so this goes through the box's own
 * adbd on localhost:5555 (shell uid; its key is accepted once on screen).
 */
class AaWifi(context: Context, private val backAfterMs: Long, private val offBelowVolts: Double) {
    private val keyDir = context.filesDir
    private var off = false
    private var standingSinceMs = SystemClock.elapsedRealtime()

    /** Switches the client WiFi off if the box just booted and AA is not up yet. */
    fun startIfBoot() {
        if (backAfterMs <= 0 || SystemClock.elapsedRealtime() > BOOT_WINDOW_MS) return
        if (shell("getprop $AA_STATE")?.trim() == "1") return
        off = shell("svc wifi disable") != null
        if (off) Log.i(TAG, "client WiFi off until Android Auto connects")
    }

    /** Call every few seconds; [volts] null = no fresh reading. */
    fun tick(volts: Double?, moving: Boolean) {
        if (!off) return
        val now = SystemClock.elapsedRealtime()
        if (moving) standingSinceMs = now
        val aa = shell("getprop $AA_STATE")?.trim() == "1"
        if (shouldRestore(aa, volts, now - standingSinceMs, backAfterMs, offBelowVolts)) {
            Log.i(TAG, "client WiFi back on (AA connected: $aa, 12V: $volts)")
            if (shell("svc wifi enable") != null) off = false
        }
    }

    private fun shell(cmd: String): String? = try {
        Dadb.create("localhost", 5555, keyPair()).use { it.shell(cmd).allOutput }
    } catch (e: Exception) {
        Log.w(TAG, "local adb \"$cmd\": ${e.message}")
        null
    }

    private fun keyPair(): AdbKeyPair {
        val priv = File(keyDir, "adbkey")
        val pub = File(keyDir, "adbkey.pub")
        if (!priv.exists()) AdbKeyPair.generate(priv, pub)
        return AdbKeyPair.read(priv, pub)
    }

    companion object {
        private const val AA_STATE = "sys.speedplay.connection.state"
        private const val BOOT_WINDOW_MS = 3 * 60_000L

        fun shouldRestore(
            aaConnected: Boolean,
            volts: Double?,
            standingMs: Long,
            backAfterMs: Long,
            offBelowVolts: Double,
        ): Boolean = aaConnected || (volts != null && volts < offBelowVolts) || standingMs >= backAfterMs
    }
}
