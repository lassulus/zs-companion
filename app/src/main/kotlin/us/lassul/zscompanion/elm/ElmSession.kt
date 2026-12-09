package us.lassul.zscompanion.elm

import android.util.Log
import java.io.IOException
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import us.lassul.zscompanion.TAG
import us.lassul.zscompanion.ble.Transport

/** Sends one command and returns its response (without the `>` prompt). */
fun interface ElmCommander {
    /**
     * Throws [ElmTimeoutException] if no prompt arrives in time and
     * [IOException] if the link is gone.
     */
    suspend fun command(cmd: String): String
}

class ElmTimeoutException(cmd: String) : IOException("no reply to $cmd")

/**
 * ELM327 command/response over a [Transport], one command in flight at a
 * time. After [MAX_TIMEOUTS] timeouts in a row the adapter is considered
 * gone and an [IOException] is thrown, so the caller reconnects.
 */
class ElmSession(
    private val transport: Transport,
    private val timeoutMs: Long = 3000,
) : ElmCommander {
    private val mutex = Mutex()
    private val assembler = ResponseAssembler()
    private var timeoutsInARow = 0

    override suspend fun command(cmd: String): String = mutex.withLock {
        // An empty line makes the ELM327 repeat its last command, which may
        // have been a CAN request: never send one.
        require(cmd.isNotBlank() && cmd.none { it == '\r' || it == '\n' }) { "bad command '$cmd'" }
        // Drop leftovers, e.g. the late reply to a timed out command.
        while (transport.incoming.tryReceive().isSuccess) Unit
        assembler.clear()

        Log.d(TAG, "> $cmd")
        transport.write("$cmd\r".toByteArray(Charsets.US_ASCII))
        val response = withTimeoutOrNull(timeoutMs) {
            var done: List<String> = emptyList()
            while (done.isEmpty()) {
                val chunk = try {
                    transport.incoming.receive()
                } catch (e: ClosedReceiveChannelException) {
                    throw IOException("link closed", e)
                }
                done = assembler.feed(String(chunk, Charsets.US_ASCII))
            }
            done.last()
        }
        if (response == null) {
            timeoutsInARow++
            Log.w(TAG, "timeout on $cmd ($timeoutsInARow in a row)")
            if (timeoutsInARow >= MAX_TIMEOUTS) throw IOException("adapter not responding")
            throw ElmTimeoutException(cmd)
        }
        timeoutsInARow = 0
        Log.d(TAG, "< ${response.trim().replace('\r', '|')}")
        response
    }

    companion object {
        const val MAX_TIMEOUTS = 3
    }
}
