package app.jarrabt.data

import java.util.Calendar

// Pure Kotlin (no Android/Firebase types) so it is unit-tested on the JVM.
// Structured working hours (design page 5). Stored on the place as `schedule`; the free-text `workingHours`
// is derived from it at save time so older readers keep working.

/** One day: [openMin] and [closeMin] are minutes from midnight; [closeMin] is above 1440 when the day runs past midnight. */
data class DayHours(val open: Boolean, val openMin: Int, val closeMin: Int) {

    /** A closed day is always valid. An open day needs 0 ≤ open < 1440 and a close within 24 h after it (24 h only from midnight). */
    val isValid: Boolean
        get() = !open || (openMin in 0 until MINUTES_PER_DAY &&
            (closeMin in (openMin + 1)..(openMin + MINUTES_PER_DAY - 1) || (openMin == 0 && closeMin == MINUTES_PER_DAY)))

    val aroundTheClock: Boolean get() = open && openMin == 0 && closeMin == MINUTES_PER_DAY

    /** Closing time as a clock time (0..1439), as the picker shows it. */
    val closeOfDay: Int get() = closeMin % MINUTES_PER_DAY

    /** Changes the opening time and keeps the closing clock time, nudging it when the two would collide. */
    fun withOpen(newOpen: Int): DayHours = rebuilt(newOpen, closeOfDay)

    /** Changes the closing clock time (0..1439); a time at or before the opening means the next day. */
    fun withCloseOfDay(c: Int): DayHours = rebuilt(openMin, c)

    private fun rebuilt(newOpen: Int, close: Int): DayHours {
        val o = newOpen.coerceIn(0, MINUTES_PER_DAY - SCHEDULE_STEP)
        var c = ((close % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        // Same clock time for open and close is only meaningful as "24 h" from midnight.
        if (c == o && o != 0) c = (c + SCHEDULE_STEP) % MINUTES_PER_DAY
        return DayHours(open, o, if (c <= o) c + MINUTES_PER_DAY else c)
    }

    companion object {
        const val MINUTES_PER_DAY = 1440
        val CLOSED = DayHours(false, 9 * 60, 23 * 60)
    }
}

/** Picker granularity in minutes (design: half-hour steps). */
const val SCHEDULE_STEP = 30

/** Display order of the week, Saturday first (as the design): [Calendar.DAY_OF_WEEK] numbers. */
val WEEK_ORDER: List<Int> = listOf(
    Calendar.SATURDAY, Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
    Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY,
)

/** Arabic day names keyed by [Calendar.DAY_OF_WEEK]. */
val ARABIC_DAY_NAMES: Map<Int, String> = mapOf(
    Calendar.SATURDAY to "السبت",
    Calendar.SUNDAY to "الأحد",
    Calendar.MONDAY to "الإثنين",
    Calendar.TUESDAY to "الثلاثاء",
    Calendar.WEDNESDAY to "الأربعاء",
    Calendar.THURSDAY to "الخميس",
    Calendar.FRIDAY to "الجمعة",
)

/** Seven days keyed by [Calendar.DAY_OF_WEEK] (1 = Sunday … 7 = Saturday). */
data class WeeklySchedule(val days: Map<Int, DayHours>) {

    init { require(days.keys == (1..7).toSet()) { "schedule needs exactly the 7 days" } }

    fun day(dayOfWeek: Int): DayHours = days.getValue(dayOfWeek)

    fun withDay(dayOfWeek: Int, hours: DayHours): WeeklySchedule = WeeklySchedule(days + (dayOfWeek to hours))

    val hasOpenDay: Boolean get() = days.values.any { it.open }

    val isValid: Boolean get() = hasOpenDay && days.values.all { it.isValid }

    /** Same hours on every open day as [source] (the design's quick way to fill a week). */
    fun copyHoursToOpenDays(source: Int): WeeklySchedule {
        val s = day(source)
        return WeeklySchedule(days.mapValues { (_, d) -> if (d.open) d.copy(openMin = s.openMin, closeMin = s.closeMin) else d })
    }

    /** Firestore shape: `{"1": {on, from, to}, …, "7": {…}}`. */
    fun toFirestore(): Map<String, Map<String, Any>> =
        days.entries.sortedBy { it.key }.associate { (k, d) -> k.toString() to mapOf<String, Any>("on" to d.open, "from" to d.openMin, "to" to d.closeMin) }

    /** Opening hours for status checks ("open now"); closed days have no slot. */
    fun toOpeningHours(): OpeningHours =
        OpeningHours(days.filterValues { it.open }.mapValues { (_, d) -> listOf(HoursSlot(d.openMin, d.closeMin)) })

    /** Arabic text readable by [parseOpeningHours], e.g. "السبت–الخميس 9 ص–11 م، الجمعة مغلق". Empty when nothing is open. */
    fun toText(): String {
        if (!hasOpenDay) return ""
        val everyDaySame = days.values.distinct().size == 1 && days.getValue(Calendar.SATURDAY).open
        if (everyDaySame) return "يومياً " + rangeText(days.getValue(Calendar.SATURDAY))
        val parts = ArrayList<String>()
        for (run in runsOf(WEEK_ORDER)) {
            val d = days.getValue(run.first())
            parts += dayLabel(run) + if (d.open) " " + rangeText(d) else " مغلق"
        }
        return parts.joinToString("، ")
    }

    private fun rangeText(d: DayHours): String =
        if (d.aroundTheClock) "24 ساعة" else "${formatClock(d.openMin)}–${formatClock(d.closeMin)}"

    /** Consecutive days (in week order) with identical hours, open or closed. */
    private fun runsOf(order: List<Int>): List<List<Int>> {
        val out = ArrayList<MutableList<Int>>()
        for (day in order) {
            val last = out.lastOrNull()
            if (last != null && sameHours(days.getValue(last.last()), days.getValue(day))) last += day else out += mutableListOf(day)
        }
        return out
    }

    private fun sameHours(a: DayHours, b: DayHours): Boolean =
        if (!a.open && !b.open) true else a.open == b.open && a.openMin == b.openMin && a.closeMin == b.closeMin

    private fun dayLabel(run: List<Int>): String {
        val first = ARABIC_DAY_NAMES.getValue(run.first())
        return if (run.size == 1) first else "$first–${ARABIC_DAY_NAMES.getValue(run.last())}"
    }

    companion object {
        /** The design's starting point: Saturday–Thursday 9 ص – 11 م, Friday closed. */
        fun default(): WeeklySchedule {
            val open = DayHours(true, 9 * 60, 23 * 60)
            return WeeklySchedule((1..7).associateWith { if (it == Calendar.FRIDAY) DayHours.CLOSED else open })
        }
    }
}

/**
 * Reads the stored `schedule` map (values straight from Firestore, hence `Any?`). Returns null for anything
 * missing or malformed instead of guessing, so the caller falls back to the free-text hours.
 */
fun parseSchedule(raw: Any?): WeeklySchedule? {
    val map = raw as? Map<*, *> ?: return null
    val days = HashMap<Int, DayHours>()
    for (day in 1..7) {
        val entry = map[day.toString()] as? Map<*, *> ?: return null
        val on = entry["on"] as? Boolean ?: return null
        val from = (entry["from"] as? Number)?.toInt() ?: return null
        val to = (entry["to"] as? Number)?.toInt() ?: return null
        val d = DayHours(on, from, to)
        if (!d.isValid) return null
        days[day] = d
    }
    return WeeklySchedule(days).takeIf { it.hasOpenDay }
}

/** Compact string form (for saved UI state): "on,from,to" per day 1..7 joined by ";". */
fun WeeklySchedule.encode(): String =
    (1..7).joinToString(";") { val d = day(it); "${if (d.open) 1 else 0},${d.openMin},${d.closeMin}" }

/** Inverse of [encode]; null for anything that is not exactly 7 well-formed days. */
fun decodeSchedule(code: String): WeeklySchedule? {
    val parts = code.split(";")
    if (parts.size != 7) return null
    val days = HashMap<Int, DayHours>()
    parts.forEachIndexed { i, p ->
        val f = p.split(",")
        if (f.size != 3) return null
        val on = when (f[0]) { "1" -> true; "0" -> false; else -> return null }
        days[i + 1] = DayHours(on, f[1].toIntOrNull() ?: return null, f[2].toIntOrNull() ?: return null)
    }
    return WeeklySchedule(days)
}

/** What readers should use: the structured schedule when the place has one, else the parsed free text. */
fun Place.openingHours(): OpeningHours? = schedule?.toOpeningHours() ?: parseOpeningHours(workingHours)

/** The hours as text for display: derived from the schedule when present, else the stored free text. */
fun Place.hoursText(): String = schedule?.toText()?.takeIf { it.isNotBlank() } ?: workingHours.trim()

/** Clock times offered by the picker for opening (0:00 … 23:30). */
val OPEN_TIME_CHOICES: List<Int> = (0 until DayHours.MINUTES_PER_DAY step SCHEDULE_STEP).toList()

/** Closing clock times offered for [d]: every half hour, except the opening time itself (unless that is midnight = 24 h). */
fun closeChoicesFor(d: DayHours): List<Int> =
    OPEN_TIME_CHOICES.filter { it != d.openMin || d.openMin == 0 }
