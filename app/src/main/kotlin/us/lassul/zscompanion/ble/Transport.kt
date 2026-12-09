package us.lassul.zscompanion.ble

import kotlinx.coroutines.channels.ReceiveChannel

/** A byte link to the adapter. [incoming] is closed when the link drops. */
interface Transport {
    val incoming: ReceiveChannel<ByteArray>

    /** Writes [data]; throws [java.io.IOException] when the link is down. */
    suspend fun write(data: ByteArray)

    fun close()
}
