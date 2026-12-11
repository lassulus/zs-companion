package us.lassul.zscompanion.poll

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import us.lassul.zscompanion.elm.ElmCommander
import us.lassul.zscompanion.elm.ElmTimeoutException
import us.lassul.zscompanion.obd.PIDS
import us.lassul.zscompanion.obd.Pid
import us.lassul.zscompanion.obd.Sensor

/** Live replies from the car, by request. */
private val CAR = mapOf(
    "22B046" to "7ED0562B04602B4",
    "22B042" to "7ED0562B04205F2",
    "22B043" to "7ED0562B0439D30",
    "22B056" to "7ED0562B0564A01",
    "22B061" to "7ED0562B0612581",
    "22B0CE" to "7ED0562B0CE0B54",
    "22B101" to "7680662B10101017C",
)

/**
 * Fake adapter: ATRV answers with the next of [volts] (the last one
 * repeats), AT commands with OK, service 22 requests from [replies]
 * ("TIMEOUT" times out, missing ones are NO DATA). Throws IOException once
 * [maxCommands] commands were sent.
 */
private class FakeElm(
    vararg volts: String,
    private val replies: Map<String, String> = CAR,
    private val maxCommands: Int = Int.MAX_VALUE,
) : ElmCommander {
    private val volts = ArrayDeque(volts.toList())
    val sent = mutableListOf<String>()

    /** Voltage of each ATRV reply, null if it is not one. */
    val readings = mutableListOf<Double?>()

    override suspend fun command(cmd: String): String {
        if (sent.size >= maxCommands) throw IOException("done")
        sent += cmd
        return when {
            cmd == "ATRV" -> {
                val v = if (volts.size > 1) volts.removeFirst() else volts.first()
                readings += v.removeSuffix("V").toDoubleOrNull()
                "$v\r"
            }
            cmd == "ATZ" -> "\r\rELM327 v2.3\r\r"
            cmd.startsWith("AT") -> "OK\r\r"
            else -> when (val r = replies[cmd]) {
                null -> "NO DATA\r\r"
                "TIMEOUT" -> throw ElmTimeoutException(cmd)
                else -> "$r\r\r"
            }
        }
    }

    /**
     * The gate: every ATSH and CAN request follows an ATRV reading at or
     * above 13.0 V with no other reading in between.
     */
    fun assertGateHeld() {
        var last: Double? = null
        var n = 0
        for (cmd in sent) {
            if (cmd == "ATRV") {
                last = readings[n++]
            } else if (cmd.startsWith("ATSH") || cmd.startsWith("22")) {
                assertTrue("$cmd sent after reading $last in $sent", last != null && last >= 13.0)
            }
        }
    }

    /** Commands after the first ATRV reading below 13.0 V. */
    fun sentAfterFirstOff(): List<String> {
        var n = 0
        for ((i, cmd) in sent.withIndex()) {
            if (cmd == "ATRV" && (readings[n++] ?: 0.0) < 13.0) return sent.drop(i + 1)
        }
        error("never off: $sent")
    }
}

private class RecordingSink : TelemetrySink {
    val gate = mutableListOf<Pair<Double?, Boolean>>()
    val values = linkedMapOf<String, String>()

    override fun adapterVoltage(volts: Double?, carOn: Boolean) {
        gate += volts to carOn
    }

    override fun reading(sensor: Sensor, state: String) {
        values[sensor.id] = state
    }
}

class PollerTest {
    private val config = PollConfig(onThresholdVolts = 13.0, voltagePollMs = 0, pidPollMs = 10_000)
    private val moving = { true }

    @Test
    fun carOnPollsEveryPidBehindAFreshReading() = runBlocking {
        val elm = FakeElm("13.7V")
        val sink = RecordingSink()
        assertTrue(Poller(elm, config, sink, moving).pollPids())
        assertEquals(
            mapOf(
                "soc" to "69.2", "pack_voltage" to "380.50", "pack_current" to "6.000",
                "pack_temperature" to "24", "soh" to "96.01", "range" to "290.0",
                "odometer_raw" to "01017C", "odometer" to "65916", "power" to "2.28",
            ),
            sink.values,
        )
        // ATSH only when the header changes, one ATRV right before each request.
        assertEquals(listOf("ATSH7E5", "ATSH760"), elm.sent.filter { it.startsWith("ATSH") })
        val requests = elm.sent.filter { it.startsWith("22") }
        assertEquals(PIDS.size, requests.size)
        for (r in requests) {
            val before = elm.sent.subList(0, elm.sent.indexOf(r)).last { !it.startsWith("ATSH") }
            assertEquals("ATRV", before)
        }
        elm.assertGateHeld()
    }

    @Test
    fun carOffSendsOnlyAtrv() = runBlocking {
        val elm = FakeElm("12.4V")
        val sink = RecordingSink()
        val poller = Poller(elm, config, sink, moving)
        assertFalse(poller.checkGate())
        assertFalse(poller.pollPids())
        assertEquals(listOf("ATRV", "ATRV"), elm.sent)
        assertEquals(listOf(12.4 to false, 12.4 to false), sink.gate)
    }

    @Test
    fun thresholdIsInclusive() = runBlocking {
        assertTrue(Poller(FakeElm("13.0V"), config, RecordingSink(), moving).checkGate())
        assertFalse(Poller(FakeElm("12.9V"), config, RecordingSink(), moving).checkGate())
    }

    @Test
    fun dropBetweenTwoPidsStopsThePoll() = runBlocking {
        // On for the first two PIDs, off before the third.
        val elm = FakeElm("13.7V", "13.6V", "12.4V", "13.7V")
        val sink = RecordingSink()
        assertFalse(Poller(elm, config, sink, moving).pollPids())
        assertEquals(listOf("ATRV", "ATSH7E5", "22B046", "ATRV", "22B042", "ATRV"), elm.sent)
        assertEquals(setOf("soc", "pack_voltage"), sink.values.keys)
        elm.assertGateHeld()
    }

    @Test
    fun unreadableVoltageCountsAsOff() = runBlocking {
        for (reply in listOf("?", "", "7ED0562B04602B4")) {
            val elm = FakeElm(reply)
            assertFalse(Poller(elm, config, RecordingSink(), moving).pollPids())
            assertEquals(listOf("ATRV"), elm.sent)
        }
    }

    @Test
    fun atrvTimeoutCountsAsOff() = runBlocking {
        val elm = ElmCommander { cmd ->
            if (cmd == "ATRV") throw ElmTimeoutException(cmd) else error("sent $cmd")
        }
        assertFalse(Poller(elm, config, RecordingSink(), moving).pollPids())
    }

    @Test
    fun failedValuesAreSkipped() = runBlocking {
        val replies = CAR + mapOf(
            "22B046" to "NO DATA",
            "22B042" to "7ED037F2231",
            "22B043" to "CAN ERROR",
            "22B056" to "?",
            "22B061" to "TIMEOUT",
        )
        val elm = FakeElm("13.7V", replies = replies)
        val sink = RecordingSink()
        assertTrue(Poller(elm, config, sink, moving).pollPids())
        assertEquals(setOf("range", "odometer_raw", "odometer"), sink.values.keys)
        // The header is set again after the timeout, power needs V and A.
        assertEquals(listOf("ATSH7E5", "ATSH7E5", "ATSH760"), elm.sent.filter { it.startsWith("ATSH") })
        elm.assertGateHeld()
    }

    @Test
    fun bodyControlModuleIsRefused() {
        val bcm = Pid(Sensor("x", "x", null, null, null), "740", "748", 0xB000) { null }
        assertThrows(IllegalArgumentException::class.java) {
            Poller(FakeElm("13.7V"), config, RecordingSink(), moving, listOf(bcm))
        }
    }

    @Test
    fun initFailureThrows() {
        val elm = ElmCommander { if (it == "ATSP6") "?\r" else "OK\r" }
        assertThrows(IOException::class.java) {
            runBlocking { Poller(elm, config, RecordingSink(), moving).initAdapter() }
        }
    }

    @Test
    fun loopPollsPidsOnlyWhileOn() {
        // On for the init poll (one reading per PID plus the loop's), then off.
        val on = Array(PIDS.size + 3) { "13.7V" }
        val elm = FakeElm(*on, "12.4V", maxCommands = 100)
        var now = 0L
        val poller = Poller(elm, config, RecordingSink(), moving, clockMs = { now.also { now += 1_000 } })
        assertThrows(IOException::class.java) { runBlocking { poller.run() } }
        assertEquals(listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATSP6"), elm.sent.take(6))
        // One PID poll: the next one is due after 10 s, i.e. 10 loop iterations.
        assertEquals(1, elm.sent.count { it == "22B046" })
        assertEquals(PIDS.size, elm.sent.count { it.startsWith("22") })
        elm.assertGateHeld()
        val afterOff = elm.sentAfterFirstOff()
        assertTrue(afterOff.isNotEmpty() && afterOff.all { it == "ATRV" })
    }

    @Test
    fun standingStillSendsNoRequestEvenWithHighVoltage() = runBlocking {
        val elm = FakeElm("13.5V")
        val sink = RecordingSink()
        val poller = Poller(elm, config, sink, { false })
        assertFalse(poller.checkGate())
        assertFalse(poller.pollPids())
        assertTrue(elm.sent.none { it.startsWith("22") || it.startsWith("ATSH") })
    }
}
