package app.jarrabt.user

import app.jarrabt.data.Event
import app.jarrabt.data.EVENT_PUBLISHED
import org.junit.Assert.assertEquals
import org.junit.Test

class EventCalendarTest {
    private fun event(place: String = "", loc: String = "", end: Long? = null) = Event(
        id = "e", title = "t", description = "", cityId = "c", placeId = "", placeName = place, locationText = loc,
        startsAtMillis = 1_000L, endsAtMillis = end, coverUrl = "", status = EVENT_PUBLISHED,
    )

    @Test fun endDefaultsToTwoHoursAfterStart() {
        assertEquals(1_000L + DEFAULT_EVENT_DURATION_MILLIS, calendarEndMillis(1_000L, null))
    }

    @Test fun endBeforeOrAtStartIsIgnored() {
        assertEquals(1_000L + DEFAULT_EVENT_DURATION_MILLIS, calendarEndMillis(1_000L, 1_000L))
        assertEquals(1_000L + DEFAULT_EVENT_DURATION_MILLIS, calendarEndMillis(1_000L, 500L))
    }

    @Test fun realEndIsKept() {
        assertEquals(9_000L, calendarEndMillis(1_000L, 9_000L))
    }

    @Test fun locationJoinsPlaceAndTextWithoutDuplicates() {
        assertEquals("مقهى، شارع النيل", calendarLocation(event(place = "مقهى", loc = "شارع النيل")))
        assertEquals("مقهى", calendarLocation(event(place = "مقهى", loc = "مقهى")))
        assertEquals("شارع النيل", calendarLocation(event(loc = " شارع النيل ")))
        assertEquals("", calendarLocation(event()))
    }
}
