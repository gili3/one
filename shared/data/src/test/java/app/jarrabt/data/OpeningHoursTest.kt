package app.jarrabt.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class OpeningHoursTest {
    private val khartoum = TimeZone.getTimeZone("Africa/Khartoum") // UTC+2, no DST
    private val utc = TimeZone.getTimeZone("UTC")

    /** Local Khartoum wall-clock time on the given December 2026 day (Thu 3, Fri 4, Sat 5). */
    private fun at(day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.DECEMBER, day, hour - 2, minute, 0) }.timeInMillis

    private fun status(text: String, day: Int, hour: Int, minute: Int = 0) = openStatusOf(text, at(day, hour, minute), khartoum)

    @Test fun weekRangeWithMeridiemMarkers() {
        val t = "السبت–الخميس 9ص–10م"
        assertEquals(OpenStatus.Open(22 * 60), status(t, 3, 19))   // Thursday 19:00
        assertEquals(OpenStatus.Closed, status(t, 3, 8))           // before opening
        assertEquals(OpenStatus.Closed, status(t, 3, 22))          // closing minute is exclusive
        assertEquals(OpenStatus.Closed, status(t, 4, 12))          // Friday is outside the range
        assertEquals(OpenStatus.Open(22 * 60), status(t, 5, 12))   // Saturday starts the range
    }

    @Test fun separateSegmentsPerDay() {
        val t = "السبت–الخميس 9ص–10م، الجمعة 2م–10م"
        assertEquals(OpenStatus.Open(22 * 60), status(t, 4, 15))
        assertEquals(OpenStatus.Closed, status(t, 4, 10))
    }

    @Test fun runsPastMidnight() {
        val t = "يومياً 6م–2ص"
        assertEquals(OpenStatus.Open(2 * 60), status(t, 3, 20))
        assertEquals(OpenStatus.Open(2 * 60), status(t, 3, 1))     // still yesterday's evening shift
        assertEquals(OpenStatus.Closed, status(t, 3, 12))
    }

    @Test fun twelvePmClosingAfterAfternoonOpeningMeansMidnight() {
        val t = "يومياً 4م–12م"
        assertEquals(OpenStatus.Open(0), status(t, 3, 23))
        assertEquals(OpenStatus.Closed, status(t, 3, 14))
    }

    @Test fun twentyFourHourNotationAndMinutes() {
        assertEquals(OpenStatus.Open(22 * 60), status("09:00–22:00", 3, 12))
        assertEquals(OpenStatus.Open(23 * 60 + 15), status("9:30ص–11:15م", 3, 10))
        assertEquals(OpenStatus.Closed, status("9:30ص–11:15م", 3, 9, 29))
    }

    @Test fun arabicIndicDigits() {
        assertEquals(OpenStatus.Open(22 * 60), status("٩ص–١٠م", 3, 12))
    }

    @Test fun aroundTheClock() {
        assertEquals(OpenStatus.Open(null), status("24 ساعة", 3, 3))
        assertEquals(OpenStatus.Open(null), status("مفتوح 24/7", 4, 15))
    }

    @Test fun aroundTheClockInWords() {
        // The text is normalized first (ى becomes ي, ة becomes ه), so the pattern must use the normalized spelling (U-11).
        assertEquals(OpenStatus.Open(null), status("على مدار الساعة", 3, 3))
        assertEquals(OpenStatus.Open(null), status("مفتوح على مدار الساعة", 4, 15))
        assertEquals(OpenStatus.Open(null), status("طوال اليوم", 5, 23))
    }

    @Test fun aroundTheClockButOneClosedDay() {
        val t = "على مدار الساعة، الجمعة مغلق"
        assertEquals(OpenStatus.Open(0), status(t, 3, 12))     // Thursday: open until midnight, Friday is closed
        assertEquals(OpenStatus.Closed, status(t, 4, 12))      // Friday
        assertEquals(OpenStatus.Open(null), status(t, 5, 12))  // Saturday, followed by another whole day
    }

    @Test fun explicitClosedDayOverridesEveryDay() {
        val t = "يومياً 9ص–5م، الجمعة مغلق"
        assertEquals(OpenStatus.Open(17 * 60), status(t, 3, 12))
        assertEquals(OpenStatus.Closed, status(t, 4, 12))
    }

    @Test fun unreadableTextIsUnknownNotGuessed() {
        assertEquals(OpenStatus.Unknown, status("", 3, 12))
        assertEquals(OpenStatus.Unknown, status("حسب الطلب", 3, 12))
        assertEquals(OpenStatus.Unknown, status("9–10", 3, 12))     // no am/pm: ambiguous
        assertEquals(OpenStatus.Unknown, status("9–10م", 3, 12))    // start marker missing: ambiguous
        assertNull(parseOpeningHours("   "))
    }

    @Test fun parserReturnsScheduleForValidText() = assertNotNull(parseOpeningHours("السبت والأحد 10ص–6م"))

    @Test fun listedDaysOnly() {
        val t = "السبت والأحد 10ص–6م"
        assertEquals(OpenStatus.Open(18 * 60), status(t, 5, 12))    // Saturday
        assertEquals(OpenStatus.Closed, status(t, 3, 12))           // Thursday
    }

    @Test fun clockLabels() {
        assertEquals("12 ص", formatClock(0))
        assertEquals("12 م", formatClock(12 * 60))
        assertEquals("1:05 م", formatClock(13 * 60 + 5))
        assertEquals("11 م", formatClock(23 * 60))
        assertEquals("9:30 ص", formatClock(9 * 60 + 30))
        assertTrue(formatClock(1440) == "12 ص")
    }
}
