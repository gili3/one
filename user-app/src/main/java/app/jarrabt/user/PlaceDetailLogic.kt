package app.jarrabt.user

import app.jarrabt.data.OpenStatus
import app.jarrabt.data.Place
import app.jarrabt.data.hoursText
import app.jarrabt.data.openingHours
import app.jarrabt.data.openStatusOf
import java.util.TimeZone

// Pure Kotlin (no Android/Compose types) so it is unit-tested on the JVM.

enum class PlaceStatusKind { OPEN, CLOSED, HOURS_ONLY, NONE }

/** What the header's status line shows: [hours] is the place's own working-hours text, never invented. */
data class PlaceStatusLine(val kind: PlaceStatusKind, val hours: String)

/**
 * Design: "مفتوح · السبت–الخميس 9 ص – 11 م". Open/closed is only claimed when the hours text could be read with
 * confidence (see OpeningHours.kt); unreadable text is shown as plain hours, and blank hours show nothing.
 */
fun placeStatusLine(workingHours: String, nowMillis: Long, zone: TimeZone): PlaceStatusLine {
    val hours = workingHours.trim()
    if (hours.isEmpty()) return PlaceStatusLine(PlaceStatusKind.NONE, "")
    return when (openStatusOf(hours, nowMillis, zone)) {
        is OpenStatus.Open -> PlaceStatusLine(PlaceStatusKind.OPEN, hours)
        OpenStatus.Closed -> PlaceStatusLine(PlaceStatusKind.CLOSED, hours)
        OpenStatus.Unknown -> PlaceStatusLine(PlaceStatusKind.HOURS_ONLY, hours)
    }
}

/**
 * Same line for a place: structured hours (set by staff in the Manage app) decide open/closed exactly; places that only
 * have free text fall back to the conservative parser.
 */
fun placeStatusLineOf(place: Place, nowMillis: Long, zone: TimeZone): PlaceStatusLine {
    val schedule = place.schedule ?: return placeStatusLine(place.workingHours, nowMillis, zone)
    val text = place.hoursText()
    if (text.isEmpty()) return PlaceStatusLine(PlaceStatusKind.NONE, "")
    return when (place.openingHours()?.statusAt(nowMillis, zone) ?: OpenStatus.Unknown) {
        is OpenStatus.Open -> PlaceStatusLine(PlaceStatusKind.OPEN, text)
        OpenStatus.Closed -> PlaceStatusLine(PlaceStatusKind.CLOSED, text)
        OpenStatus.Unknown -> PlaceStatusLine(PlaceStatusKind.HOURS_ONLY, text)
    }
}

/** One row of the weekly table on the overview tab: the day's name and its hours text, or null hours when closed. */
data class DayRow(val dayOfWeek: Int, val dayName: String, val hours: String?, val aroundTheClock: Boolean, val isToday: Boolean)

/** Rows in the design's week order (Saturday first); empty when the place has no structured schedule. */
fun weeklyRows(place: Place, today: Int): List<DayRow> {
    val schedule = place.schedule ?: return emptyList()
    return app.jarrabt.data.WEEK_ORDER.map { d ->
        val h = schedule.day(d)
        val text = when {
            !h.open -> null
            h.aroundTheClock -> ""
            else -> "${app.jarrabt.data.formatClock(h.openMin)} – ${app.jarrabt.data.formatClock(h.closeMin)}"
        }
        DayRow(d, app.jarrabt.data.ARABIC_DAY_NAMES.getValue(d), text, h.aroundTheClock, d == today)
    }
}

/**
 * The count shown next to "حفظ". The stored count is recomputed by a Cloud Function a moment after a save,
 * so the user's own toggle is applied locally on top of the value read when the page loaded.
 */
fun shownSaveCount(stored: Long, savedWhenLoaded: Boolean, savedNow: Boolean): Long {
    val delta = when {
        savedNow && !savedWhenLoaded -> 1L
        !savedNow && savedWhenLoaded -> -1L
        else -> 0L
    }
    return (stored + delta).coerceAtLeast(0L)
}

/** Photos from visitors' approved experiences, newest experience first, skipping blocked authors. */
fun visitorPhotos(experiences: List<app.jarrabt.data.Experience>, blocked: Set<String>): List<String> =
    experiences.filter { it.userId !in blocked }.flatMap { it.photos }
