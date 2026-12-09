package us.lassul.zscompanion.elm

import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import us.lassul.zscompanion.ble.Transport

/** Answers each command with the next scripted list of notifications. */
private class ScriptedTransport(vararg replies: List<String>) : Transport {
    private val replies = ArrayDeque(replies.toList())
    val written = mutableListOf<String>()
    override val incoming = Channel<ByteArray>(Channel.UNLIMITED)

    override suspend fun write(data: ByteArray) {
        written += String(data, Charsets.US_ASCII)
        replies.removeFirstOrNull()?.forEach { incoming.send(it.toByteArray()) }
    }

    override fun close() {
        incoming.close()
    }
}

class ElmSessionTest {
    @Test
    fun splitNotificationsMakeOneResponse() = runBlocking {
        val t = ScriptedTransport(listOf("7ED05", "62B0460", "2B4\r", "\r>"))
        assertEquals("7ED0562B04602B4\r\r", ElmSession(t).command("22B046"))
        assertEquals(listOf("22B046\r"), t.written)
    }

    @Test
    fun staleBytesAreDroppedBeforeTheNextCommand() = runBlocking {
        val t = ScriptedTransport(emptyList(), listOf("13.7V\r>"))
        val s = ElmSession(t, timeoutMs = 50)
        assertThrows(ElmTimeoutException::class.java) { runBlocking { s.command("ATRV") } }
        t.incoming.send("late\r>".toByteArray())
        assertEquals("13.7V\r", s.command("ATRV"))
    }

    @Test
    fun repeatedTimeoutsMeanTheLinkIsGone() = runBlocking {
        val s = ElmSession(ScriptedTransport(), timeoutMs = 10)
        repeat(ElmSession.MAX_TIMEOUTS - 1) {
            assertThrows(ElmTimeoutException::class.java) { runBlocking { s.command("ATRV") } }
        }
        val e = assertThrows(IOException::class.java) { runBlocking { s.command("ATRV") } }
        assertEquals(IOException::class.java, e.javaClass)
    }

    @Test
    fun closedLinkThrows() = runBlocking {
        val t = ScriptedTransport()
        t.close()
        assertThrows(IOException::class.java) { runBlocking { ElmSession(t).command("ATRV") } }
        Unit
    }

    @Test
    fun emptyCommandIsRefused() {
        // An empty line would repeat the previous (maybe CAN) command.
        val s = ElmSession(ScriptedTransport())
        for (cmd in listOf("", " ", "ATRV\r22B046")) {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { s.command(cmd) } }
        }
    }
}
