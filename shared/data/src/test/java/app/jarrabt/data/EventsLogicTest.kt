package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class EventsLogicTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val hour = 3_600_000L
    private val day = 24 * hour
    private fun event(id: String, start: Long, end: Long? = null) = Event(id, "فعالية $id", "", "khartoum", "", "", "الخرطوم", start, end, "", EVENT_PUBLISHED)

    @Test fun aStartedEventWithAnEndStaysUntilItEnds() {
        val e = event("a", start = 10 * day, end = 10 * day + 5 * hour)
        assertFalse(e.hasEnded(10 * day + 2 * hour, utc))
        assertFalse(e.hasEnded(10 * day + 5 * hour, utc))
        assertTrue(e.hasEnded(10 * day + 5 * hour + 1, utc))
    }

    @Test fun anEventWithoutAnEndLastsThroughItsStartDay() {
        val e = event("a", start = 10 * day + 9 * hour)
        assertFalse(e.hasEnded(10 * day + 20 * hour, utc))
        assertFalse(e.hasEnded(11 * day - 1, utc))
        assertTrue(e.hasEnded(11 * day, utc))
    }

    @Test fun theDayEndFollowsTheZone() {
        val khartoum = TimeZone.getTimeZone("Africa/Khartoum") // UTC+2
        val e = event("a", start = 10 * day + 21 * hour) // 23:00 local on day 10
        assertFalse(e.hasEnded(10 * day + 21 * hour + 30 * 60_000, khartoum))
        assertTrue(e.hasEnded(10 * day + 22 * hour + 1, khartoum)) // after local midnight
    }

    @Test fun currentAndUpcomingDropsFinishedOnesSortsBySoonestStartAndCaps() {
        val now = 10 * day + 12 * hour
        val list = listOf(
            event("future2", 12 * day), event("done", 9 * day, end = 9 * day + hour), event("running", 10 * day + 8 * hour, end = 10 * day + 18 * hour),
            event("future1", 11 * day), event("doneToday", 10 * day, end = 10 * day + 2 * hour),
        )
        assertEquals(listOf("running", "future1", "future2"), currentAndUpcoming(list, now, utc, 10).map { it.id })
        assertEquals(listOf("running", "future1"), currentAndUpcoming(list, now, utc, 2).map { it.id })
    }
}
