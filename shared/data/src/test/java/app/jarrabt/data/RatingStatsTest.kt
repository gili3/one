package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class RatingStatsTest {
    @Test fun emptyDistributionHasZeroFractions() {
        val bars = ratingBars(emptyMap())
        assertEquals(listOf(5, 4, 3, 2, 1), bars.map { it.star })
        assertEquals(0f, bars.sumOf { it.fraction.toDouble() }.toFloat(), 0f)
    }

    @Test fun fractionsAreSharesOfTheTotal() {
        val bars = ratingBars(mapOf(5 to 3L, 4 to 1L)).associateBy { it.star }
        assertEquals(0.75f, bars.getValue(5).fraction, 0.0001f)
        assertEquals(0.25f, bars.getValue(4).fraction, 0.0001f)
        assertEquals(0L, bars.getValue(1).count)
    }
}
