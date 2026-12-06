package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class PlaceSearchTest {
    private val khartoum = TimeZone.getTimeZone("Africa/Khartoum")
    private val utc = TimeZone.getTimeZone("UTC")
    /** Thursday 3 Dec 2026, 19:00 in Khartoum. */
    private val now: Long = Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.DECEMBER, 3, 17, 0, 0) }.timeInMillis
    private val origin = 15.5007 to 32.5599

    private fun place(
        id: String, name: String, category: String = "cafe", address: String = "", description: String = "",
        lat: Double = 15.5007, lng: Double = 32.5599, rating: Double = 0.0, count: Long = 0, hours: String = "",
    ) = Place(
        id = id, name = name, categoryId = category, cityId = "khartoum", description = description, address = address,
        lat = lat, lng = lng, geohash = "", photos = emptyList(), phone = "", workingHours = hours,
        status = "active", featured = false, ratingAvg = rating, ratingCount = count,
    )

    private fun prepared(vararg p: Place, categoryNames: Map<String, String> = mapOf("cafe" to "مقهى", "rest" to "مطعم")) =
        p.map { searchPlaceOf(it, categoryNames[it.categoryId].orEmpty()) }

    private fun run(
        list: List<SearchPlace>, query: String = "", filters: SearchFilters = SearchFilters(), o: Pair<Double, Double>? = null,
    ) = searchPlaces(list, query, filters, o, now, khartoum)

    @Test fun normalizationFoldsVariants() {
        assertEquals("احمد", normalizeArabic("أَحْمَد"))
        assertEquals("مقهي الحديقه", normalizeArabic("مقهى الحديقة"))
        assertEquals("3", normalizeArabic("٣"))
        assertEquals("a b", normalizeArabic("  A   b "))
    }

    @Test fun blankQueryReturnsEverythingByRating() {
        val list = prepared(place("a", "أ", rating = 3.0, count = 2), place("b", "ب", rating = 4.5, count = 9), place("c", "ج"))
        assertEquals(listOf("b", "a", "c"), run(list).map { it.place.id })
    }

    @Test fun matchesInsideNameIgnoringSpellingVariants() {
        val list = prepared(place("1", "مقهى الحديقة"), place("2", "مطعم النيل", category = "rest"))
        assertEquals(listOf("1"), run(list, "حديقه").map { it.place.id })
        assertEquals(listOf("1"), run(list, "مقهي").map { it.place.id })
    }

    @Test fun matchesCategoryAddressAndDescription() {
        val list = prepared(
            place("1", "الركن", category = "rest", address = "شارع النيل"),
            place("2", "بيت القهوة", description = "قهوة مختصة"),
        )
        assertEquals(listOf("1"), run(list, "مطعم").map { it.place.id })
        assertEquals(listOf("1"), run(list, "شارع النيل").map { it.place.id })
        assertEquals(listOf("2"), run(list, "مختصه").map { it.place.id })
    }

    @Test fun everyWordMustMatch() {
        val list = prepared(place("1", "مقهى الحديقة"), place("2", "مقهى النيل"))
        assertEquals(listOf("1"), run(list, "مقهى حديقة").map { it.place.id })
        assertTrue(run(list, "مقهى جبل").isEmpty())
    }

    @Test fun nameMatchesRankAboveOtherFields() {
        val list = prepared(
            place("addr", "الركن", address = "بجوار نيل كافيه", rating = 5.0, count = 50),
            place("name", "نيل كافيه", rating = 1.0, count = 1),
        )
        assertEquals(listOf("name", "addr"), run(list, "نيل").map { it.place.id })
    }

    @Test fun categoryFilter() {
        val list = prepared(place("1", "أ", category = "cafe"), place("2", "ب", category = "rest"))
        assertEquals(listOf("2"), run(list, filters = SearchFilters(categoryId = "rest")).map { it.place.id })
    }

    @Test fun openNowKeepsOnlyPlacesKnownToBeOpen() {
        val list = prepared(
            place("open", "أ", hours = "يومياً 9ص–10م"),
            place("closed", "ب", hours = "يومياً 6ص–9ص"),
            place("unknown", "ج", hours = "حسب الطلب"),
            place("none", "د"),
        )
        val hits = run(list, filters = SearchFilters(openNow = true))
        assertEquals(listOf("open"), hits.map { it.place.id })
        assertEquals(OpenStatus.Open(22 * 60), hits.single().status)
        assertEquals(OpenStatus.Closed, run(list).first { it.place.id == "closed" }.status)
    }

    @Test fun nearestSortsByDistanceAndPutsUnlocatedLast() {
        val list = prepared(
            place("far", "أ", lat = 15.55, lng = 32.5599, rating = 5.0, count = 10),
            place("unset", "ب", lat = 0.0, lng = 0.0, rating = 5.0, count = 10),
            place("near", "ج", lat = 15.51, lng = 32.5599, rating = 1.0, count = 1),
        )
        val hits = run(list, filters = SearchFilters(sort = SearchSort.NEAREST), o = origin)
        assertEquals(listOf("near", "far", "unset"), hits.map { it.place.id })
        assertNull(hits.last().distanceM)
        assertTrue(hits.first().distanceM!! < hits[1].distanceM!!)
    }

    @Test fun noOriginMeansNoDistances() {
        val hits = run(prepared(place("1", "أ")))
        assertNull(hits.single().distanceM)
    }

    @Test fun eventQueryMatch() {
        val e = Event("e1", "أمسية شعرية", "", "khartoum", "", "", "المقرن", now, null, "", EVENT_PUBLISHED)
        assertTrue(e.matchesQuery(""))
        assertTrue(e.matchesQuery("شعريه"))
        assertTrue(e.matchesQuery("المقرن"))
        assertTrue(!e.matchesQuery("مسرح"))
    }
}
