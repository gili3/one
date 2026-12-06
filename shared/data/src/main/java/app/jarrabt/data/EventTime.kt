package app.jarrabt.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// SimpleDateFormat (not java.time): minSdk is 24 and core-library desugaring is not enabled.

private fun formatter(pattern: String, zone: TimeZone, locale: Locale): SimpleDateFormat =
    SimpleDateFormat(pattern, locale).apply { timeZone = zone }

private fun sameDay(a: Long, b: Long, zone: TimeZone): Boolean {
    val ca = Calendar.getInstance(zone).apply { timeInMillis = a }
    val cb = Calendar.getInstance(zone).apply { timeInMillis = b }
    return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) && ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
}

/** e.g. "الخميس 3 ديسمبر · 7:00 م" — the home card line. */
fun formatEventStart(startMillis: Long, zone: TimeZone, locale: Locale): String =
    formatter("EEEE d MMMM · h:mm a", zone, locale).format(Date(startMillis))

/** Start, plus the end time when it is the same day, or the full end when the event spans days. */
fun formatEventRange(startMillis: Long, endMillis: Long?, zone: TimeZone, locale: Locale): String {
    val start = formatEventStart(startMillis, zone, locale)
    if (endMillis == null) return start
    return if (sameDay(startMillis, endMillis, zone)) "$start – ${formatter("h:mm a", zone, locale).format(Date(endMillis))}"
    else "$start – ${formatEventStart(endMillis, zone, locale)}"
}

/** The Material date picker works in UTC: the UTC midnight that shows the same calendar day as [millis] in [zone]. */
fun utcMidnightOfLocalDate(millis: Long, zone: TimeZone): Long {
    val local = Calendar.getInstance(zone).apply { timeInMillis = millis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

/** Inverse: a date picked as UTC midnight plus a wall-clock time in [zone] → the real instant. */
fun combineDateAndTime(pickedUtcMidnight: Long, hour: Int, minute: Int, zone: TimeZone): Long {
    val picked = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = pickedUtcMidnight }
    return Calendar.getInstance(zone).apply {
        clear()
        set(picked.get(Calendar.YEAR), picked.get(Calendar.MONTH), picked.get(Calendar.DAY_OF_MONTH), hour, minute, 0)
    }.timeInMillis
}
