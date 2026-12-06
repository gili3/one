package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class EventsTest {
    private val khartoum = TimeZone.getTimeZone("Africa/Khartoum") // UTC+2, no DST: stable in tests
    private val utc = TimeZone.getTimeZone("UTC")

    /** Thursday 3 Dec 2026, 19:00 in Khartoum = 17:00 UTC. */
    private val thursday7pm: Long = Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.DECEMBER, 3, 17, 0, 0) }.timeInMillis
    private val hour = 3_600_000L

    private fun draft(
        title: String = "أمسية شعرية", description: String = "", cityId: String = "khartoum", location: String = "المقرن",
        start: Long? = thursday7pm, end: Long? = null, status: String = EVENT_PUBLISHED, publishAt: Long? = null,
    ) = EventDraft(null, title, description, cityId, "", "", location, start, end, "", status, publishAtMillis = publishAt)

    // ---- validation (mirrors firestore.rules validEventBody) ----
    @Test fun validDraftPasses() = assertNull(draft().validate())
    @Test fun titleTooShortOrLongFails() {
        assertEquals(EventError.TITLE, draft(title = " a ").validate())
        assertEquals(EventError.TITLE, draft(title = "x".repeat(EVENT_TITLE_MAX + 1)).validate())
        assertNull(draft(title = "x".repeat(EVENT_TITLE_MAX)).validate())
    }
    @Test fun blankCityOrLocationFails() {
        assertEquals(EventError.CITY, draft(cityId = " ").validate())
        assertEquals(EventError.LOCATION, draft(location = "  ").validate())
        assertEquals(EventError.LOCATION, draft(location = "x".repeat(EVENT_LOCATION_MAX + 1)).validate())
    }
    @Test fun descriptionLimit() {
        assertEquals(EventError.DESCRIPTION, draft(description = "x".repeat(EVENT_DESCRIPTION_MAX + 1)).validate())
        assertNull(draft(description = "x".repeat(EVENT_DESCRIPTION_MAX)).validate())
    }
    @Test fun startIsRequiredAndEndCannotPrecedeIt() {
        assertEquals(EventError.START, draft(start = null).validate())
        assertEquals(EventError.END_BEFORE_START, draft(end = thursday7pm - 1).validate())
        assertNull(draft(end = thursday7pm).validate())
        assertNull(draft(end = thursday7pm + 2 * hour).validate())
    }
    @Test fun unknownStatusFails() {
        assertEquals(EventError.STATUS, draft(status = "live").validate())
        // A scheduled event also needs its publish time (T28-4), so give every status one that is valid for it.
        EVENT_STATUSES.forEach { assertNull(draft(status = it, publishAt = thursday7pm - hour).validate()) }
    }
    @Test fun scheduledNeedsPublishTimeNotAfterStart() {
        assertEquals(EventError.PUBLISH_AT, draft(status = EVENT_SCHEDULED).validate())
        assertEquals(EventError.PUBLISH_AT, draft(status = EVENT_SCHEDULED, publishAt = thursday7pm + 1).validate())
        assertNull(draft(status = EVENT_SCHEDULED, publishAt = thursday7pm).validate())
        // Other statuses ignore the publish time.
        assertNull(draft(status = EVENT_DRAFT, publishAt = thursday7pm + hour).validate())
    }

    // ---- date formatting (English locale: the structure is what is under test) ----
    @Test fun startLineHasWeekdayDateAndTimeInTheGivenZone() {
        val s = formatEventStart(thursday7pm, khartoum, Locale.ENGLISH)
        assertTrue(s, s.contains("Thursday") && s.contains("3 December") && s.contains("7:00") && s.contains("PM"))
        // The same instant in UTC is 5 PM: the zone must be honoured.
        assertTrue(formatEventStart(thursday7pm, utc, Locale.ENGLISH).contains("5:00"))
    }
    @Test fun rangeOnTheSameDayAppendsOnlyTheEndTime() {
        val s = formatEventRange(thursday7pm, thursday7pm + 2 * hour, khartoum, Locale.ENGLISH)
        assertTrue(s, s.contains("7:00") && s.contains(" – 9:00") && !s.contains("Friday"))
    }
    @Test fun rangeAcrossDaysShowsTheFullEnd() {
        val s = formatEventRange(thursday7pm, thursday7pm + 24 * hour, khartoum, Locale.ENGLISH)
        assertTrue(s, s.contains("Thursday 3 December") && s.contains("Friday 4 December"))
    }
    @Test fun rangeWithoutEndEqualsTheStartLine() {
        assertEquals(formatEventStart(thursday7pm, khartoum, Locale.ENGLISH), formatEventRange(thursday7pm, null, khartoum, Locale.ENGLISH))
    }

    // ---- date-picker helpers (the picker speaks UTC midnight) ----
    @Test fun pickerRoundTripKeepsTheInstant() {
        val lateEvening = thursday7pm + 4 * hour + 30 * 60_000L // 23:30 Khartoum, still Dec 3 locally
        assertEquals(lateEvening, combineDateAndTime(utcMidnightOfLocalDate(lateEvening, khartoum), 23, 30, khartoum))
    }
    @Test fun pickerRoundTripAcrossTheUtcDayBoundary() {
        val justAfterMidnightLocal = thursday7pm + 5 * hour + 30 * 60_000L // 00:30 on Dec 4 in Khartoum = 22:30Z on Dec 3
        val pickedUtcMidnight = utcMidnightOfLocalDate(justAfterMidnightLocal, khartoum)
        val expectedDay = Calendar.getInstance(utc).apply { timeInMillis = pickedUtcMidnight }
        assertEquals(4, expectedDay.get(Calendar.DAY_OF_MONTH)) // the local calendar day, not the UTC one
        assertEquals(justAfterMidnightLocal, combineDateAndTime(pickedUtcMidnight, 0, 30, khartoum))
    }

    @Test fun scheduledEventNeedsAPublishTimeNotAfterItsStart() {
        val base = draft(status = EVENT_SCHEDULED)
        assertEquals(EventError.PUBLISH_AT, base.validate())
        assertEquals(EventError.PUBLISH_AT, base.copy(publishAtMillis = thursday7pm + 1).validate())
        assertNull(base.copy(publishAtMillis = thursday7pm - 3_600_000).validate())
        assertNull(base.copy(publishAtMillis = thursday7pm).validate())
        assertNull(draft(status = EVENT_PUBLISHED).validate()) // publishAt is ignored unless scheduled
    }
}
