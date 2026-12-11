package us.lassul.zscompanion

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.SystemClock
import us.lassul.zscompanion.obd.ODOMETER

/**
 * The latest odometer reading for other apps, read-only and without a
 * permission: content://us.lassul.zscompanion.odometer gives one row
 * (`km`, `read_at` in epoch millis), or none before the first reading
 * since the process started.
 */
class OdometerProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val cursor = MatrixCursor(arrayOf("km", "read_at"), 1)
        odometerRow(Telemetry.values[ODOMETER.id], System.currentTimeMillis(), SystemClock.elapsedRealtime())
            ?.let { cursor.addRow(arrayOf<Any>(it.km, it.readAtMs)) }
        return cursor
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read-only")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("read-only")

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("read-only")
}

class OdometerRow(val km: Int, val readAtMs: Long)

/**
 * [value] (the odometer sensor state, read at elapsed-realtime `atMs`) as
 * km and epoch millis, given the current [nowMs] and [elapsedMs]; null if
 * there is no reading or it is not a whole number.
 */
fun odometerRow(value: Telemetry.Value?, nowMs: Long, elapsedMs: Long): OdometerRow? {
    val km = value?.state?.toIntOrNull() ?: return null
    return OdometerRow(km, nowMs - (elapsedMs - value.atMs))
}
