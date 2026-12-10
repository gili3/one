package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeSectionsTest {
    private fun place(id: String, avg: Double = 0.0, count: Long = 0, created: Long = 0) = Place(
        id = id, name = id, categoryId = "c", cityId = "x", description = "", address = "", lat = 0.0, lng = 0.0, geohash = "",
        photos = emptyList(), phone = "", status = "active", featured = false, ratingAvg = avg, ratingCount = count, createdAtMillis = created,
    )

    @Test fun unratedPlacesNeverAppearInTopRated() {
        val out = rankTopRated(listOf(place("a", 0.0, 0), place("b", 4.0, 2)))
        assertEquals(listOf("b"), out.map { it.id })
    }

    @Test fun oneFiveStarRatingDoesNotBeatManyGoodOnes() {
        // The mean of the rated places is about 4.0, so a single 5 is pulled down to about 4.3 while 50 ratings of 4.8 stay near 4.75.
        val out = rankTopRated(listOf(place("lucky", 5.0, 1), place("solid", 4.8, 50), place("mid", 3.0, 40)))
        assertEquals(listOf("solid", "lucky", "mid"), out.map { it.id })
    }

    @Test fun sameScoreGoesToTheOneWithMoreRatings() {
        val out = rankTopRated(listOf(place("few", 4.0, 2), place("many", 4.0, 9)))
        assertEquals(listOf("many", "few"), out.map { it.id })
    }

    @Test fun tieOnEverythingFallsBackToIdSoOrderIsStable() {
        val out = rankTopRated(listOf(place("b", 4.0, 5), place("a", 4.0, 5)))
        assertEquals(listOf("a", "b"), out.map { it.id })
    }

    @Test fun emptyOrAllUnratedGivesEmpty() {
        assertTrue(rankTopRated(emptyList()).isEmpty())
        assertTrue(rankTopRated(listOf(place("a"), place("b"))).isEmpty())
    }

    @Test fun bayesianPullsTowardTheMeanAndHandlesZero() {
        assertEquals(4.0, bayesianScore(5.0, 0, 4.0), 1e-9)
        assertEquals(4.5, bayesianScore(5.0, 3, 4.0, 3), 1e-9)
        assertEquals(0.0, bayesianScore(5.0, 0, 4.0, 0), 1e-9)
    }

    @Test fun newPlacesAreTheUnratedOnesNewestFirst() {
        val out = selectNewPlaces(listOf(place("old", created = 1), place("rated", 5.0, 1, created = 9), place("new", created = 5)))
        assertEquals(listOf("new", "old"), out.map { it.id })
    }

    @Test fun noUnratedPlacesMeansNoSection() {
        assertTrue(selectNewPlaces(listOf(place("r", 4.0, 1))).isEmpty())
    }
}
