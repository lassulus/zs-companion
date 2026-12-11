package us.lassul.zscompanion.poll

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import us.lassul.zscompanion.TAG

/**
 * GPS speed of the box: [invoke] is true while the latest fix is fresh and
 * at least [minSpeedKmh]. No GPS, no permission or no fix counts as not
 * moving, so the car is never queried then.
 */
class Movement(context: Context, private val minSpeedKmh: Double) : () -> Boolean {
    private val lm = context.getSystemService(LocationManager::class.java)

    @Volatile private var last: Location? = null
    private val listener = LocationListener { last = it }

    @SuppressLint("MissingPermission")
    fun start() {
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
        } catch (e: SecurityException) {
            Log.w(TAG, "no location permission: never polling the car")
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "no GPS: never polling the car")
        }
    }

    fun stop() = lm.removeUpdates(listener)

    /** The latest GPS fix, if any. */
    fun lastFix(): Location? = last

    override fun invoke(): Boolean {
        val l = last ?: return false
        val ageMs = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000
        return isMoving(ageMs, if (l.hasSpeed()) l.speed.toDouble() else null, minSpeedKmh)
    }

    companion object {
        const val MAX_FIX_AGE_MS = 5_000L

        /** [speedMs] in m/s, null if the fix has no speed. */
        fun isMoving(ageMs: Long, speedMs: Double?, minSpeedKmh: Double): Boolean =
            ageMs <= MAX_FIX_AGE_MS && speedMs != null && speedMs * 3.6 >= minSpeedKmh
    }
}
