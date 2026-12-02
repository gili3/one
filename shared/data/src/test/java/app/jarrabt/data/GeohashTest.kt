package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GeohashTest {
    @Test
    fun knownValue() {
        // Reference example from the geohash specification: (57.64911, 10.40744) -> u4pruydqqvj
        assertEquals("u4pruydqqvj", Geohash.encode(57.64911, 10.40744, 11))
    }

    @Test
    fun precisionIsRespected() {
        assertEquals(9, Geohash.encode(15.5, 32.5).length)
    }

    @Test
    fun cellsAroundContainsCenterAndHasNineCells() {
        val cells = Geohash.cellsAround(15.5007, 32.5599, 6)
        assertEquals(9, cells.size)
        assertEquals(true, Geohash.encode(15.5007, 32.5599, 6) in cells)
    }

    @Test
    fun radiusPrecisionCoversRadius() {
        for (r in listOf(500.0, 1000.0, 3000.0)) {
            val p = Geohash.precisionForRadius(r)
            val (latDeg, lngDeg) = Geohash.cellSizeDeg(p)
            assertEquals(true, latDeg * 111_320.0 >= r)
            assertEquals(true, lngDeg * 111_320.0 >= r)
        }
    }

    @Test
    fun distanceIsReasonable() {
        // ~0.01 degree of latitude is about 1.11 km
        val d = Geohash.distanceMeters(15.0, 32.0, 15.01, 32.0)
        assertEquals(1113.0, d, 15.0)
    }
}
