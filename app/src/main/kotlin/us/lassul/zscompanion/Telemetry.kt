package us.lassul.zscompanion

import java.util.concurrent.ConcurrentHashMap

/** Latest state for the UI, written by [PollService]. */
object Telemetry {
    /** [atMs] is SystemClock.elapsedRealtime() of the reading. */
    class Value(val state: String, val atMs: Long)

    @Volatile
    var connection: String = "stopped"

    /** null: not connected or no reading. */
    @Volatile
    var carOn: Boolean? = null

    /** Latest state per sensor id, including the adapter voltage. */
    val values = ConcurrentHashMap<String, Value>()
}
