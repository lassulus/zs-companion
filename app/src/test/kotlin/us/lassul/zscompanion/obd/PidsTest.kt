package us.lassul.zscompanion.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import us.lassul.zscompanion.elm.DidReply
import us.lassul.zscompanion.elm.parseDidReply

class PidsTest {
    private fun pid(id: String) = PIDS.single { it.sensor.id == id }

    /** Decodes a live reply line the way the poller does. */
    private fun decode(id: String, line: String): Double? {
        val p = pid(id)
        val r = parseDidReply("$line\r\r", p.rxHeader, p.did)
        assertTrue("$line: $r", r is DidReply.Data)
        return p.decode((r as DidReply.Data).bytes)
    }

    @Test
    fun soc() = assertEquals(69.2, decode("soc", "7ED0562B04602B4")!!, 1e-9)

    @Test
    fun packVoltage() = assertEquals(380.5, decode("pack_voltage", "7ED0562B04205F2")!!, 1e-9)

    @Test
    fun packCurrentChargingIsPositive() =
        assertEquals(6.0, decode("pack_current", "7ED0562B0439D30")!!, 1e-9)

    @Test
    fun packCurrentDischargingIsNegative() =
        assertEquals(-25.0, decode("pack_current", "7ED0562B0439858")!!, 1e-9)

    @Test
    fun packTemperatureFromFirstByte() =
        assertEquals(24.0, decode("pack_temperature", "7ED0562B0564A01")!!, 1e-9)

    @Test
    fun soh() = assertEquals(96.01, decode("soh", "7ED0562B0612581")!!, 1e-9)

    @Test
    fun range() = assertEquals(290.0, decode("range", "7ED0562B0CE0B54")!!, 1e-9)

    @Test
    fun odometer() = assertEquals(65916.0, decode("odometer", "7680662B10101017C")!!, 1e-9)

    @Test
    fun shortDataDecodesToNull() {
        for (p in PIDS) assertNull(p.sensor.id, p.decode(ByteArray(0)))
    }

    @Test
    fun bodyControlModuleIsNeverPolled() {
        assertTrue(PIDS.none { it.header == "740" })
    }

    @Test
    fun sensorIdsAreUnique() = assertEquals(SENSORS.size, SENSORS.map { it.id }.toSet().size)

    @Test
    fun formatUsesDotAndSensorDecimals() {
        assertEquals("69.2", pid("soc").sensor.format(69.2))
        assertEquals("65916", pid("odometer").sensor.format(65916.0))
    }
}
