package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueLogicTest {
    @Test fun onlyWaitingQueuesAreOldestFirst() {
        assertTrue(experiencesOldestFirst("pending"))
        assertFalse(experiencesOldestFirst("approved"))
        assertFalse(experiencesOldestFirst("rejected"))
        assertFalse(experiencesOldestFirst("hidden"))
        assertTrue(reportsOldestFirst(ReportFilter.OPEN))
        assertFalse(reportsOldestFirst(ReportFilter.PROCESSED))
        assertFalse(reportsOldestFirst(ReportFilter.ALL))
    }

    @Test fun lastPageIsDetectedByShortAnswer() {
        assertFalse(isLastPage(30, 30))
        assertTrue(isLastPage(29, 30))
        assertTrue(isLastPage(0, 30))
    }

    @Test fun mergePageKeepsOrderAndDropsRepeats() {
        val merged = mergePage(listOf("a", "b", "c"), listOf("c", "d", "b", "e")) { it }
        assertEquals(listOf("a", "b", "c", "d", "e"), merged)
    }

    @Test fun mergePageDropsRepeatsInsideTheNewPageToo() {
        assertEquals(listOf("a", "b"), mergePage(listOf("a"), listOf("b", "b")) { it })
    }

    @Test fun staleEditComparesSecondsAndNanos() {
        assertFalse(isStaleEdit(10, 5, 10, 5))
        assertTrue(isStaleEdit(10, 5, 11, 5))
        assertTrue(isStaleEdit(10, 5, 10, 6)) // same second, a later save
        assertFalse(isStaleEdit(0, 0, 0, 0)) // never stamped, nobody saved since
        assertTrue(isStaleEdit(0, 0, 3, 0)) // opened a place with no stamp; it was saved meanwhile
    }
}
