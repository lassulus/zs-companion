package us.lassul.zscompanion.poll

import android.util.Log
import java.io.IOException
import kotlinx.coroutines.delay
import us.lassul.zscompanion.TAG
import us.lassul.zscompanion.elm.DidReply
import us.lassul.zscompanion.elm.ElmCommander
import us.lassul.zscompanion.elm.ElmTimeoutException
import us.lassul.zscompanion.elm.isOk
import us.lassul.zscompanion.elm.parseDidReply
import us.lassul.zscompanion.elm.parseVoltage
import us.lassul.zscompanion.obd.PACK_CURRENT
import us.lassul.zscompanion.obd.PACK_VOLTAGE
import us.lassul.zscompanion.obd.PIDS
import us.lassul.zscompanion.obd.POWER
import us.lassul.zscompanion.obd.Pid
import us.lassul.zscompanion.obd.Sensor
import us.lassul.zscompanion.obd.format
import us.lassul.zscompanion.obd.toHex

data class PollConfig(
    val onThresholdVolts: Double = 13.0,
    val voltagePollMs: Long = 2_000,
    val pidPollMs: Long = 10_000,
)

/** Where the poller's results go (UI state, MQTT). */
interface TelemetrySink {
    /** [volts] is null if ATRV gave no reading; [carOn] is the gate state. */
    fun adapterVoltage(volts: Double?, carOn: Boolean)

    fun reading(sensor: Sensor, state: String)
}

/** Headers that must never be addressed: 740 is the body control module. */
private val FORBIDDEN_HEADERS = setOf("740")

private val INIT = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATSP6")

/**
 * The voltage gate and the PID poll.
 *
 * The car honks and refuses to lock if anything talks on the CAN bus while
 * it is being locked, and the 12 V supply at the adapter (`ATRV`, which
 * does not touch the bus) drops below [PollConfig.onThresholdVolts] as soon
 * as the car is off. So every CAN request (and its `ATSH`) directly follows
 * an `ATRV` reading at or above the threshold; after a reading below it (or
 * no reading) the poll stops and only `ATRV` is sent.
 */
class Poller(
    private val elm: ElmCommander,
    private val config: PollConfig,
    private val sink: TelemetrySink,
    private val pids: List<Pid> = PIDS,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private var header: String? = null

    init {
        require(pids.none { it.header in FORBIDDEN_HEADERS }) { "forbidden header in PID list" }
    }

    /** Resets and configures the adapter; throws [IOException] if it refuses. */
    suspend fun initAdapter() {
        header = null
        for (cmd in INIT) {
            val reply = elm.command(cmd)
            if (cmd != "ATZ" && !isOk(reply)) throw IOException("$cmd failed: ${reply.trim()}")
        }
    }

    /** Runs the gate loop until the link fails (throws [IOException]). */
    suspend fun run(): Nothing {
        initAdapter()
        var lastPidPoll: Long? = null
        while (true) {
            val now = clockMs()
            if (checkGate() && (lastPidPoll == null || now - lastPidPoll >= config.pidPollMs)) {
                lastPidPoll = now
                pollPids()
            }
            delay(config.voltagePollMs)
        }
    }

    /** Reads `ATRV`; true if the car is on. No reading counts as off. */
    suspend fun checkGate(): Boolean {
        val volts = try {
            parseVoltage(elm.command("ATRV"))
        } catch (e: ElmTimeoutException) {
            null
        }
        val on = volts != null && volts >= config.onThresholdVolts
        sink.adapterVoltage(volts, on)
        return on
    }

    /**
     * Polls every PID once, re-checking the gate before each one. Returns
     * false if the gate closed during the poll.
     */
    suspend fun pollPids(): Boolean {
        val values = HashMap<String, Double>()
        for (pid in pids) {
            if (!checkGate()) {
                Log.i(TAG, "car off, PID poll stopped before ${pid.sensor.id}")
                return false
            }
            try {
                val value = request(pid) ?: continue
                values[pid.sensor.id] = value
                sink.reading(pid.sensor, pid.sensor.format(value))
            } catch (e: ElmTimeoutException) {
                header = null
                Log.w(TAG, "${pid.sensor.id}: ${e.message}")
            }
        }
        val v = values[PACK_VOLTAGE.id]
        val a = values[PACK_CURRENT.id]
        if (v != null && a != null) sink.reading(POWER, POWER.format(v * a / 1000))
        return true
    }

    private suspend fun request(pid: Pid): Double? {
        if (header != pid.header) {
            val reply = elm.command("ATSH${pid.header}")
            if (!isOk(reply)) {
                header = null
                Log.w(TAG, "ATSH${pid.header} failed: ${reply.trim()}")
                return null
            }
            header = pid.header
        }
        return when (val reply = parseDidReply(elm.command("22%04X".format(pid.did)), pid.rxHeader, pid.did)) {
            is DidReply.Data -> {
                val hex = reply.bytes.toHex()
                if (pid.logRaw || pid.rawSensor != null) Log.i(TAG, "${pid.sensor.id} raw $hex")
                pid.rawSensor?.let { sink.reading(it, hex) }
                pid.decode(reply.bytes).also {
                    if (it == null) Log.w(TAG, "${pid.sensor.id}: cannot decode $hex")
                }
            }
            is DidReply.Negative -> {
                Log.w(TAG, "${pid.sensor.id}: negative response NRC %02X".format(reply.nrc))
                null
            }
            is DidReply.Error -> {
                Log.w(TAG, "${pid.sensor.id}: ${reply.reason}")
                null
            }
        }
    }
}
