package app.jarrabt.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationMathTest {
    @Test
    fun roundsToSixDecimals() {
        assertEquals(15.500712, roundCoord(15.50071234567), 0.0)
        assertEquals(-32.559999, roundCoord(-32.5599994), 0.0)
    }

    @Test
    fun roundingKeepsValuesInRange() {
        assertEquals(90.0, roundCoord(90.0), 0.0)
        assertEquals(-180.0, roundCoord(-180.0), 0.0)
    }

    @Test
    fun confirmNeedsStreetLevelZoom() {
        assertFalse(canConfirm(12f))
        assertTrue(canConfirm(MIN_CONFIRM_ZOOM))
        assertTrue(canConfirm(18f))
        assertTrue(TAP_ZOOM >= MIN_CONFIRM_ZOOM - 1f)
    }
}
