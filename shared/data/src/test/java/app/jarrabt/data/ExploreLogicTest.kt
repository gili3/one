package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExploreLogicTest {
    private fun exp(id: String, status: String = "approved", photos: List<String> = listOf("p"), text: String = "") = Experience(
        id = id, userId = "u", userName = "س", placeId = "p", placeName = "", lat = 0.0, lng = 0.0, text = text, photos = photos, videos = emptyList(),
        rating = 5, visitDateMillis = 0, status = status, likeCount = 0, commentCount = 0, createdAtMillis = 0,
    )

    @Test fun onlyApprovedWithEnoughContentIsEligible() {
        assertTrue(exp("a").isExploreEligible())
        assertFalse(exp("a", status = "pending").isExploreEligible())
        assertFalse(exp("a", status = "rejected").isExploreEligible())
        assertFalse(exp("a", photos = emptyList(), text = "قصير").isExploreEligible())
        assertTrue(exp("a", photos = emptyList(), text = "x".repeat(EXPLORE_MIN_TEXT_CHARS)).isExploreEligible())
    }

    @Test fun mergeKeepsRankedFirstAndDoesNotRepeat() {
        val out = mergeWithLatest(listOf(exp("a"), exp("b")), listOf(exp("b"), exp("c"), exp("d")))
        assertEquals(listOf("a", "b", "c", "d"), out.map { it.id })
    }

    @Test fun mergeWithEmptyRankedIsTheLatest() {
        assertEquals(listOf("x"), mergeWithLatest(emptyList(), listOf(exp("x"))).map { it.id })
    }

    @Test fun slicesWalkTheWholeListOnce() {
        val ids = (1..45).map { "e$it" }
        val first = exploreSlice(ids, 0, 20)
        assertEquals(20, first.ids.size); assertEquals(20, first.next)
        val second = exploreSlice(ids, first.next!!, 20)
        assertEquals("e21", second.ids.first()); assertEquals(40, second.next)
        val third = exploreSlice(ids, second.next!!, 20)
        assertEquals(5, third.ids.size); assertNull(third.next)
    }

    @Test fun sliceBeyondTheEndIsEmptyAndFinal() {
        val s = exploreSlice(listOf("a"), 5, 20)
        assertTrue(s.ids.isEmpty()); assertNull(s.next)
    }
}
