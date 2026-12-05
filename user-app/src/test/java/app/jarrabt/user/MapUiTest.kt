package app.jarrabt.user

import app.jarrabt.data.OpenStatus
import app.jarrabt.data.Place
import app.jarrabt.data.SearchHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapUiTest {
    private fun place(id: String, lat: Double = 15.5, lng: Double = 32.5) = Place(
        id = id, name = id, categoryId = "cafe", cityId = "khartoum", description = "", address = "",
        lat = lat, lng = lng, geohash = "", photos = emptyList(), phone = "",
        status = "active", featured = false, ratingAvg = 0.0, ratingCount = 0,
    )

    private fun hit(p: Place) = SearchHit(p, "مقهى", null, OpenStatus.Unknown)

    @Test fun cityPlacesWithoutALocationAreNotDrawn() {
        val ui = MapUi(places = listOf(place("a"), place("unset", lat = 0.0, lng = 0.0), place("b")))
        assertEquals(listOf("a", "b"), ui.visible.map { it.id })
    }

    @Test fun nearbyModeDrawsNearbyResultsInsteadOfTheCity() {
        val ui = MapUi(places = listOf(place("a"), place("b")), nearbyRadius = 500, nearby = listOf(place("b")))
        assertEquals(listOf("b"), ui.visible.map { it.id })
    }

    @Test fun typingDrawsOnlyTheMatches() {
        val ui = MapUi(places = listOf(place("a"), place("b")), query = "b", results = listOf(hit(place("b"))))
        assertTrue(ui.searching)
        assertEquals(listOf("b"), ui.visible.map { it.id })
    }

    @Test fun aQueryWithNoMatchesDrawsNothing() {
        val ui = MapUi(places = listOf(place("a")), query = "zzz", results = emptyList())
        assertTrue(ui.visible.isEmpty())
    }

    @Test fun blankQueryIsNotASearch() {
        val ui = MapUi(places = listOf(place("a")), query = "   ")
        assertFalse(ui.searching)
        assertEquals(listOf("a"), ui.visible.map { it.id })
    }
}
