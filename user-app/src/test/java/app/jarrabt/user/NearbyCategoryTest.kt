package app.jarrabt.user

import app.jarrabt.data.Place
import org.junit.Assert.assertEquals
import org.junit.Test

class NearbyCategoryTest {
    private fun place(id: String, category: String) = Place(
        id = id, name = id, categoryId = category, cityId = "khartoum", description = "", address = "",
        lat = 15.5, lng = 32.5, geohash = "", photos = emptyList(), phone = "",
        status = "active", featured = false, ratingAvg = 0.0, ratingCount = 0,
    )

    private val all = listOf(place("a", "cafe"), place("b", "park"), place("c", "cafe"))

    @Test fun noCategoryKeepsEverything() {
        assertEquals(listOf("a", "b", "c"), all.inCategory(null).map { it.id })
    }

    @Test fun aCategoryKeepsOnlyItsPlacesInOrder() {
        assertEquals(listOf("a", "c"), all.inCategory("cafe").map { it.id })
        assertEquals(emptyList<Place>(), all.inCategory("museum"))
    }
}
