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
    val onThresholdVolts: Double,
    val voltagePollMs: Long,
    val pidPollMs: Long,
)

/** Where the poller's results go (UI state, MQTT). */
interface TelemetrySink {
    /** [volts] is null if ATRV gave no reading; [carOn] is the gate state (on and moving). */
    fun adapterVoltage(volts: Double?, carOn: Boolean)

    fun reading(sensor: Sensor, state: String)
}

/** Headers that must never be addressed: 740 is the body control module. */
private val FORBIDDEN_HEADERS = setOf("740")

private val INIT = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH1", "ATSP6")

/**
 * The gate and the PID poll.
 *
 * Any CAN request to a locked car sets off its alarm (also while charging,
 * also BMS-only), and the 12 V at the adapter cannot tell locked from
 * driving: the parked car wakes itself to ~13.5 V. So a request is only
 * sent while the car [moving] (a moving car cannot be locked) AND the
 * adapter reads at least [PollConfig.onThresholdVolts] (`ATRV`, which does
 * not touch the bus). Every CAN request (and its `ATSH`) directly follows
 * such a check; when it fails the poll stops and only `ATRV` is sent.
 */
class Poller(
    private val elm: ElmCommander,
    private val config: PollConfig,
    private val sink: TelemetrySink,
    private val moving: () -> Boolean,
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

    /** Reads `ATRV`; true if the car is on and moving. No reading counts as off. */
    suspend fun checkGate(): Boolean {
        val volts = try {
            parseVoltage(elm.command("ATRV"))
        } catch (e: ElmTimeoutException) {
            null
        }
        val on = volts != null && volts >= config.onThresholdVolts && moving()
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
                Log.i(TAG, "car off or stopped, PID poll stopped before ${pid.sensor.id}")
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
