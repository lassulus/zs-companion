package us.lassul.zscompanion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import us.lassul.zscompanion.obd.ODOMETER
import us.lassul.zscompanion.obd.format

class OdometerRowTest {
    @Test
    fun readingAsKmAndWallClockTime() {
        // read 90 s before now: elapsed 1_000_000 then, 1_090_000 now
        val row = odometerRow(Telemetry.Value(ODOMETER.format(23456.0), 1_000_000), 1_700_000_090_000, 1_090_000)!!
        assertEquals(23456, row.km)
        assertEquals(1_700_000_000_000, row.readAtMs)
    }

    @Test
    fun noReading() {
        assertNull(odometerRow(null, 1_700_000_000_000, 1_000))
    }

    @Test
    fun notAWholeNumber() {
        assertNull(odometerRow(Telemetry.Value("23456.5", 0), 1_700_000_000_000, 1_000))
        assertNull(odometerRow(Telemetry.Value("", 0), 1_700_000_000_000, 1_000))
    }
}
