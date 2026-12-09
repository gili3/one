package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryLogicTest {
    @Test fun newestFirstAndDuplicatesMoveUp() {
        var h = emptyList<String>()
        h = addToSearchHistory(h, "قهوة")
        h = addToSearchHistory(h, "مطعم")
        h = addToSearchHistory(h, "  قهوة  ")
        assertEquals(listOf("قهوة", "مطعم"), h)
    }

    @Test fun duplicatesIgnoreCase() {
        assertEquals(listOf("Pizza"), addToSearchHistory(listOf("pizza"), "Pizza"))
    }

    @Test fun tooShortIsIgnoredAndWhitespaceCollapsed() {
        assertEquals(emptyList<String>(), addToSearchHistory(emptyList(), "ق"))
        assertEquals(emptyList<String>(), addToSearchHistory(emptyList(), "   "))
        assertEquals(listOf("بحر كورنيش"), addToSearchHistory(emptyList(), "بحر \n  كورنيش"))
    }

    @Test fun listIsCutToMaxAndLongQueryTruncated() {
        var h = emptyList<String>()
        for (i in 1..12) h = addToSearchHistory(h, "بحث $i")
        assertEquals(SEARCH_HISTORY_MAX, h.size)
        assertEquals("بحث 12", h.first())
        assertEquals(SEARCH_HISTORY_MAX_CHARS, addToSearchHistory(emptyList(), "ب".repeat(200)).single().length)
    }

    @Test fun removeIgnoresCase() {
        assertEquals(listOf("b1"), removeFromSearchHistory(listOf("A1", "b1"), "a1"))
    }

    @Test fun encodeDecodeRoundTripAndCleansBadStorage() {
        val h = listOf("قهوة", "مطعم بحري")
        assertEquals(h, decodeSearchHistory(encodeSearchHistory(h)))
        assertEquals(listOf("أ ب", "جد"), decodeSearchHistory("أ   ب\n\nx\nأ ب\nجد"))
        assertEquals(emptyList<String>(), decodeSearchHistory(null))
        assertEquals(SEARCH_HISTORY_MAX, decodeSearchHistory((1..20).joinToString("\n") { "بحث $it" }).size)
    }
}
