package app.jarrabt.user

import app.jarrabt.data.EXPERIENCE_TAG_KEYS
import app.jarrabt.data.DayHours
import app.jarrabt.data.Experience
import app.jarrabt.data.Place
import app.jarrabt.data.WeeklySchedule
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceDetailLogicTest {
    private val utc = TimeZone.getTimeZone("UTC")

    /** Thursday 3 Dec 2026, 12:00 UTC. */
    private val thursdayNoon: Long = Calendar.getInstance(utc).apply { clear(); set(2026, Calendar.DECEMBER, 3, 12, 0, 0) }.timeInMillis

    @Test fun openWhenInsideReadableHours() {
        val s = placeStatusLine("السبت–الخميس 9ص–11م", thursdayNoon, utc)
        assertEquals(PlaceStatusKind.OPEN, s.kind)
        assertEquals("السبت–الخميس 9ص–11م", s.hours)
    }

    @Test fun closedWhenTodayIsMarkedClosed() {
        assertEquals(PlaceStatusKind.CLOSED, placeStatusLine("يومياً 9ص–11م، الخميس مغلق", thursdayNoon, utc).kind)
    }

    @Test fun unreadableHoursAreShownButNeverClaimedOpenOrClosed() {
        val s = placeStatusLine("حسب الطلب", thursdayNoon, utc)
        assertEquals(PlaceStatusKind.HOURS_ONLY, s.kind)
        assertEquals("حسب الطلب", s.hours)
    }

    @Test fun blankHoursShowNothing() {
        assertEquals(PlaceStatusKind.NONE, placeStatusLine("   ", thursdayNoon, utc).kind)
    }

    @Test fun saveCountAppliesOnlyTheUsersOwnChange() {
        assertEquals(5L, shownSaveCount(5, savedWhenLoaded = false, savedNow = false))
        assertEquals(6L, shownSaveCount(5, savedWhenLoaded = false, savedNow = true))
        assertEquals(4L, shownSaveCount(5, savedWhenLoaded = true, savedNow = false))
        assertEquals(5L, shownSaveCount(5, savedWhenLoaded = true, savedNow = true))
        assertEquals(0L, shownSaveCount(0, savedWhenLoaded = true, savedNow = false))
    }

    @Test fun everyQuickTagKeyHasALabel() {
        EXPERIENCE_TAG_KEYS.forEach { assertNotNull(it, experienceTagLabelRes(it)) }
        assertNull(experienceTagLabelRes("bogus"))
    }

    private fun exp(id: String, user: String, vararg photos: String) = Experience(
        id = id, userId = user, userName = user, placeId = "p", placeName = "p", lat = 0.0, lng = 0.0, text = "",
        photos = photos.toList(), videos = emptyList(), rating = 5, visitDateMillis = 0, status = "approved",
        likeCount = 0, commentCount = 0, createdAtMillis = 0,
    )

    @Test fun visitorPhotosSkipBlockedAuthors() {
        val list = listOf(exp("1", "a", "a1", "a2"), exp("2", "b", "b1"), exp("3", "c", "c1"))
        assertEquals(listOf("a1", "a2", "c1"), visitorPhotos(list, setOf("b")))
    }

    private fun place(schedule: WeeklySchedule?, text: String = "") = Place(
        id = "p", name = "مقهى", categoryId = "c", cityId = "k", description = "", address = "", lat = 15.5, lng = 32.5,
        geohash = "", photos = emptyList(), phone = "", workingHours = text, status = "active", featured = false,
        ratingAvg = 0.0, ratingCount = 0, schedule = schedule,
    )

    @Test fun structuredHoursDecideOpenAndClosedAndShowDerivedText() {
        val p = place(WeeklySchedule.default())
        val open = placeStatusLineOf(p, thursdayNoon, utc)
        assertEquals(PlaceStatusKind.OPEN, open.kind)
        assertEquals("السبت–الخميس 9 ص–11 م، الجمعة مغلق", open.hours)
        val fridayNoon = thursdayNoon + 24 * 60 * 60 * 1000L
        assertEquals(PlaceStatusKind.CLOSED, placeStatusLineOf(p, fridayNoon, utc).kind)
    }

    @Test fun structuredHoursBeatStaleFreeText() {
        // The free text says closed on Thursday, the structured schedule says open: the schedule wins.
        val p = place(WeeklySchedule.default(), text = "يومياً 9ص–11م، الخميس مغلق")
        assertEquals(PlaceStatusKind.OPEN, placeStatusLineOf(p, thursdayNoon, utc).kind)
    }

    @Test fun placesWithoutAScheduleKeepTheTextBehaviour() {
        assertEquals(PlaceStatusKind.OPEN, placeStatusLineOf(place(null, "السبت–الخميس 9ص–11م"), thursdayNoon, utc).kind)
        assertEquals(PlaceStatusKind.HOURS_ONLY, placeStatusLineOf(place(null, "حسب الطلب"), thursdayNoon, utc).kind)
        assertEquals(PlaceStatusKind.NONE, placeStatusLineOf(place(null, ""), thursdayNoon, utc).kind)
    }

    @Test fun weeklyRowsListTheWeekSaturdayFirstAndMarkToday() {
        val s = WeeklySchedule.default().withDay(Calendar.SUNDAY, DayHours(true, 0, 1440))
        val rows = weeklyRows(place(s), today = Calendar.THURSDAY)
        assertEquals(listOf("السبت", "الأحد", "الإثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة"), rows.map { it.dayName })
        assertEquals("9 ص – 11 م", rows[0].hours)
        assertEquals(true, rows[1].aroundTheClock)
        assertNull(rows[6].hours)                       // Friday closed
        assertEquals(listOf(Calendar.THURSDAY), rows.filter { it.isToday }.map { it.dayOfWeek })
        assertEquals(emptyList<DayRow>(), weeklyRows(place(null, "السبت 9ص–11م"), today = Calendar.THURSDAY))
    }
}
