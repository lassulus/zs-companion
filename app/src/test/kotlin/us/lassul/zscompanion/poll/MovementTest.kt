package us.lassul.zscompanion.poll

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementTest {
    @Test
    fun movingNeedsAFreshFixAboveTheMinimumSpeed() {
        assertTrue(Movement.isMoving(ageMs = 1_000, speedMs = 2.0, minSpeedKmh = 7.0)) // 7.2 km/h
        assertFalse(Movement.isMoving(ageMs = 1_000, speedMs = 1.9, minSpeedKmh = 7.0))
        assertFalse(Movement.isMoving(ageMs = 6_000, speedMs = 20.0, minSpeedKmh = 7.0))
        assertFalse(Movement.isMoving(ageMs = 1_000, speedMs = null, minSpeedKmh = 7.0))
    }
}
