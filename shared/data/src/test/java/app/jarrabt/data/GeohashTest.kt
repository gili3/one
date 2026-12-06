package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test fun coverCellsStaysSmallAndContainsEveryPointInTheCircle() {
        val lat = 15.5007; val lng = 32.5599; val radius = 10_000.0
        val cells = Geohash.coverCells(lat, lng, radius)
        assertTrue(cells.size in 1..40)
        // finer than the old ~20 km cells: precision 5 or more
        assertTrue(cells.all { it.length >= 5 })
        val rnd = java.util.Random(7)
        repeat(500) {
            val bearing = rnd.nextDouble() * 2 * Math.PI
            val d = Math.sqrt(rnd.nextDouble()) * radius
            val la = lat + Math.toDegrees(d * Math.cos(bearing) / 6_371_000.0)
            val ln = lng + Math.toDegrees(d * Math.sin(bearing) / (6_371_000.0 * Math.cos(Math.toRadians(lat))))
            if (Geohash.distanceMeters(lat, lng, la, ln) > radius) return@repeat
            val hash = Geohash.encode(la, ln, 9)
            assertTrue("$la,$ln not covered", cells.any { hash.startsWith(it) })
        }
    }

    @Test fun coverCellsFallsBackToCoarserCellsForHugeRadius() {
        val cells = Geohash.coverCells(15.5, 32.5, 300_000.0)
        assertTrue(cells.size in 1..40)
    }
}
