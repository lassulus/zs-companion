package us.lassul.zscompanion.obd

/**
 * A published value. [deviceClass] and [stateClass] are Home Assistant's;
 * a sensor without [unit] publishes text.
 */
data class Sensor(
    val id: String,
    val name: String,
    val unit: String?,
    val deviceClass: String?,
    val stateClass: String?,
    val decimals: Int = 0,
)

/**
 * A service 22 request: send [did] to [header], the answer comes from
 * [rxHeader]. [decode] gets the bytes after the `62 <DID>` echo and returns
 * null if they do not fit. [rawSensor] also publishes the bytes as hex;
 * [logRaw] only logs them.
 */
class Pid(
    val sensor: Sensor,
    val header: String,
    val rxHeader: String,
    val did: Int,
    val rawSensor: Sensor? = null,
    val logRaw: Boolean = false,
    val decode: (ByteArray) -> Double?,
)

private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

private fun u16(b: ByteArray): Int? = if (b.size < 2) null else (u8(b, 0) shl 8) or u8(b, 1)

private fun u24Last(b: ByteArray): Int? =
    if (b.size < 3) null else (u8(b, b.size - 3) shl 16) or (u8(b, b.size - 2) shl 8) or u8(b, b.size - 1)

private const val MEASUREMENT = "measurement"

val ADAPTER_VOLTAGE = Sensor("adapter_voltage", "12V at adapter", "V", "voltage", MEASUREMENT, 1)
val PACK_VOLTAGE = Sensor("pack_voltage", "HV pack voltage", "V", "voltage", MEASUREMENT, 2)
val PACK_CURRENT = Sensor("pack_current", "HV pack current", "A", "current", MEASUREMENT, 3)

/** Pack voltage * pack current; positive = charging. */
val POWER = Sensor("power", "HV power", "kW", "power", MEASUREMENT, 2)

val ODOMETER = Sensor("odometer", "Odometer", "km", "distance", "total_increasing")

// BMS: 7E5 -> 7ED. Body control (740) must never be queried: it makes
// the car refuse to lock.
private const val BMS = "7E5"
private const val BMS_RX = "7ED"

/** Everything polled while the car is on, in poll order. */
val PIDS: List<Pid> = listOf(
    Pid(Sensor("soc", "SoC (BMS raw)", "%", "battery", MEASUREMENT, 1), BMS, BMS_RX, 0xB046) {
        u16(it)?.let { v -> v / 10.0 }
    },
    Pid(PACK_VOLTAGE, BMS, BMS_RX, 0xB042) { u16(it)?.let { v -> v * 0.25 } },
    Pid(PACK_CURRENT, BMS, BMS_RX, 0xB043) { u16(it)?.let { v -> (v - 40000) * 0.025 } },
    // Unverified: community lists say A/2-40, which gives -3 °C for the
    // sample 4A taken at ~25 °C; A-50 (24 °C) fits it. Raw bytes are logged.
    Pid(Sensor("pack_temperature", "HV pack temperature", "°C", "temperature", MEASUREMENT), BMS, BMS_RX, 0xB056, logRaw = true) {
        if (it.isEmpty()) null else u8(it, 0) - 50.0
    },
    Pid(Sensor("soh", "SoH", "%", null, MEASUREMENT, 2), BMS, BMS_RX, 0xB061) { u16(it)?.let { v -> v / 100.0 } },
    Pid(Sensor("range", "Range", "km", "distance", MEASUREMENT, 1), BMS, BMS_RX, 0xB0CE) { u16(it)?.let { v -> v / 10.0 } },
    // Unverified: last 3 data bytes as a km counter; raw hex is published.
    Pid(
        ODOMETER, "760", "768", 0xB101,
        rawSensor = Sensor("odometer_raw", "Odometer raw", null, null, null),
    ) { u24Last(it)?.toDouble() },
)

/** All published sensors, for MQTT discovery and the UI. */
val SENSORS: List<Sensor> =
    listOf(ADAPTER_VOLTAGE) + PIDS.map { it.sensor } + POWER + PIDS.mapNotNull { it.rawSensor }

fun ByteArray.toHex(): String = joinToString("") { "%02X".format(it.toInt() and 0xFF) }

fun Sensor.format(value: Double): String = "%.${decimals}f".format(java.util.Locale.ROOT, value)
