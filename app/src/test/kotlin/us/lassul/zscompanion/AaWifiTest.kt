package us.lassul.zscompanion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AaWifiTest {
    private fun restore(aa: Boolean, volts: Double?, standingMs: Long) =
        AaWifi.shouldRestore(aa, volts, standingMs, backAfterMs = 300_000, offBelowVolts = 12.5)

    @Test
    fun wifiStaysOffWhileTheCarIsOnWithoutAa() {
        assertFalse(restore(aa = false, volts = 13.4, standingMs = 60_000))
        assertFalse(restore(aa = false, volts = null, standingMs = 60_000))
    }

    @Test
    fun wifiComesBackWithAaCarOffOrAfterStandingLong() {
        assertTrue(restore(aa = true, volts = 13.4, standingMs = 0))
        assertTrue(restore(aa = false, volts = 11.8, standingMs = 0))
        assertTrue(restore(aa = false, volts = 13.4, standingMs = 300_000))
    }
}
