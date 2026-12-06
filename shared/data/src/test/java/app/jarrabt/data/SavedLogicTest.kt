package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SavedLogicTest {
    private fun place(id: String, lat: Double = 15.5, lng: Double = 32.5, cover: String = "", hours: String = "", category: String = "cafe") = Place(
        id = id, name = "مكان $id", categoryId = category, cityId = "khartoum", description = "", address = "", lat = lat, lng = lng, geohash = "",
        photos = emptyList(), coverUrl = cover, phone = "", workingHours = hours, status = "active", featured = false, ratingAvg = 0.0, ratingCount = 0,
    )

    private val utc = TimeZone.getTimeZone("UTC")
    private val places = mapOf("a" to place("a", lat = 15.60), "b" to place("b", lat = 15.51), "c" to place("c", lat = 0.0, lng = 0.0))
    private val refs = listOf(
        SavedPlaceRef("a", 300, listOf("g1")),
        SavedPlaceRef("gone", 250, listOf("g1")),
        SavedPlaceRef("b", 200, listOf("g1", "g2")),
        SavedPlaceRef("c", 100),
    )
    private val names = mapOf("cafe" to "مقهى")
    private fun hits(group: String? = null, sort: SavedSort = SavedSort.RECENT, origin: Pair<Double, Double>? = null) =
        savedHits(refs, places, names, group, sort, origin, 0L) { utc }

    @Test fun recentKeepsSavedOrderAndSkipsMissingPlaces() = assertEquals(listOf("a", "b", "c"), hits().map { it.place.id })

    @Test fun groupFilterKeepsOnlyMembers() {
        assertEquals(listOf("a", "b"), hits("g1").map { it.place.id })
        assertEquals(listOf("b"), hits("g2").map { it.place.id })
        assertTrue(hits("nope").isEmpty())
    }

    @Test fun categoryNameAndDistanceAreFilled() {
        val h = hits(origin = 15.5 to 32.5)
        assertEquals("مقهى", h.first().categoryName)
        assertTrue(h.first { it.place.id == "a" }.distanceM!! > h.first { it.place.id == "b" }.distanceM!!)
        assertNull(hits().first().distanceM) // no origin → no distance
    }

    @Test fun nearestSortPutsClosestFirstAndUnlocatedLast() {
        assertEquals(listOf("b", "a", "c"), hits(sort = SavedSort.NEAREST, origin = 15.5 to 32.5).map { it.place.id })
        assertNull(hits(sort = SavedSort.NEAREST, origin = 15.5 to 32.5).last().distanceM) // (0,0) place has no distance
    }

    @Test fun groupCardsCountOnlyAvailablePlacesAndPickNewestImage() {
        val withImg = places + ("a" to place("a", cover = "https://x/a.jpg")) + ("b" to place("b", cover = "https://x/b.jpg"))
        val cards = groupCards(listOf(PlaceGroup("g1", "أصدقاء", 1), PlaceGroup("g2", "عائلة", 2), PlaceGroup("g3", "فارغة", 3)), refs, withImg)
        assertEquals(listOf(2, 1, 0), cards.map { it.placeCount }) // "gone" is not counted
        assertEquals("https://x/a.jpg", cards[0].coverUrl) // newest member with an image
        assertEquals("https://x/b.jpg", cards[1].coverUrl)
        assertEquals("", cards[2].coverUrl)
    }

    @Test fun groupNameRules() {
        val existing = listOf(PlaceGroup("g1", "مفضّلتي", 1))
        assertEquals(GroupNameIssue.EMPTY, groupNameIssue("  ", existing))
        assertEquals(GroupNameIssue.TOO_LONG, groupNameIssue("م".repeat(MAX_GROUP_NAME + 1), existing))
        assertEquals(GroupNameIssue.DUPLICATE, groupNameIssue("مفضلتي", existing)) // diacritics/spelling normalised
        assertNull(groupNameIssue("مفضلتي", existing, ignoreId = "g1")) // renaming to itself is fine
        assertNull(groupNameIssue("سفر", existing))
    }

    @Test fun groupCapAppliesToNewGroupsOnly() {
        val full = (1..MAX_GROUPS).map { PlaceGroup("g$it", "مجموعة $it", it.toLong()) }
        assertEquals(GroupNameIssue.LIMIT, groupNameIssue("جديدة", full))
        assertNull(groupNameIssue("اسم آخر", full, ignoreId = "g1"))
    }

    private fun event(id: String, start: Long, end: Long? = null) = Event(id, "فعالية $id", "", "khartoum", "", "", "الخرطوم", start, end, "", EVENT_PUBLISHED)

    @Test fun eventsAreOverOnlyAfterTheirEnd() {
        assertTrue(event("x", 100).isOver(101))
        assertFalse(event("x", 100).isOver(100))
        assertFalse(event("x", 100, end = 500).isOver(300)) // started, not finished
        assertTrue(event("x", 100, end = 500).isOver(501))
    }

    @Test fun savedEventsOrderUpcomingSoonestThenPastNewestFirst() {
        val list = listOf(event("p1", 10), event("u2", 900), event("p2", 50), event("u1", 600), event("run", 90, end = 2000))
        assertEquals(listOf("run", "u1", "u2", "p2", "p1"), orderSavedEvents(list, 100).map { it.id })
    }

    @Test fun aFailedLookupKeepsTheEarlierCopy() {
        val old = place("a", lat = 15.7)
        val r = resolveSavedPlaces(PlaceLookup(found = mapOf("b" to place("b")), failedIds = setOf("a")), previous = mapOf("a" to old))
        assertEquals(setOf("a", "b"), r.places.keys)
        assertEquals(old, r.places["a"])
        assertFalse(r.incomplete)
    }

    @Test fun aFailedLookupWithNoEarlierCopyIsIncomplete() {
        val r = resolveSavedPlaces(PlaceLookup(found = mapOf("b" to place("b")), failedIds = setOf("a")), previous = emptyMap())
        assertEquals(setOf("b"), r.places.keys)
        assertTrue(r.incomplete)
    }

    @Test fun aRemovedPlaceIsNotAFailureAndIsNotKept() {
        // "a" was readable before; now the read succeeded but the place is gone/archived: it is neither found nor failed.
        val r = resolveSavedPlaces(PlaceLookup(found = emptyMap(), failedIds = emptySet()), previous = mapOf("a" to place("a")))
        assertTrue(r.places.isEmpty())
        assertFalse(r.incomplete)
    }

    @Test fun freshCopiesWinOverEarlierOnes() {
        val fresh = place("a", lat = 16.0)
        val r = resolveSavedPlaces(PlaceLookup(found = mapOf("a" to fresh), failedIds = emptySet()), previous = mapOf("a" to place("a", lat = 15.0)))
        assertEquals(fresh, r.places["a"])
    }

    @Test fun mergeAppendsOnlyRefsNotAlreadyHeldAndKeepsOrder() {
        val first = listOf(SavedPlaceRef("a", 300), SavedPlaceRef("b", 200))
        val next = listOf(SavedPlaceRef("b", 200), SavedPlaceRef("c", 100), SavedPlaceRef("c", 90))
        assertEquals(listOf("a", "b", "c"), mergeSavedRefs(first, next).map { it.placeId })
        assertEquals(first, mergeSavedRefs(first, emptyList()))
    }
}
