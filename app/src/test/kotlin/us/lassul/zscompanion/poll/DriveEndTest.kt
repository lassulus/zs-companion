package us.lassul.zscompanion.poll

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveEndTest {
    @Test
    fun firesOnceWhenTheCarIsSwitchedOffAfterMoving() {
        val d = DriveEnd(offBelowVolts = 12.5)
        val fired = listOf(
            d.update(13.4, moving = false), // parked, on: no drive yet
            d.update(13.4, moving = true),
            d.update(13.0, moving = false), // stopped, still on
            d.update(11.8, moving = false), // switched off
            d.update(11.7, moving = false),
            d.update(null, moving = false),
        )
        assertEquals(listOf(false, false, false, true, false, false), fired)
    }

    @Test
    fun aLostLinkWhileMovingIsNoDriveEnd() {
        val d = DriveEnd(offBelowVolts = 12.5)
        d.update(13.4, moving = true)
        assertEquals(false, d.update(null, moving = true))
        assertEquals(true, d.update(null, moving = false))
    }
}
