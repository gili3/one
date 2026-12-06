package app.jarrabt.data

import java.util.Calendar

// Pure Kotlin (no Android/Firebase types) so it is unit-tested on the JVM.
// Structured working hours (design page 5). Stored on the place as `schedule`; the free-text `workingHours`
// is derived from it at save time so older readers keep working.

/**
 * One day: [openMin] and [closeMin] are minutes from midnight; [closeMin] is above 1440 when the day runs past midnight.
 * A day may have a second shift ([secondOpenMin]..[secondCloseMin], e.g. a break in the afternoon); both or neither are set.
 */
data class DayHours(
    val open: Boolean,
    val openMin: Int,
    val closeMin: Int,
    val secondOpenMin: Int? = null,
    val secondCloseMin: Int? = null,
) {

    private val firstShiftValid: Boolean
        get() = openMin in 0 until MINUTES_PER_DAY &&
            (closeMin in (openMin + 1)..(openMin + MINUTES_PER_DAY - 1) || (openMin == 0 && closeMin == MINUTES_PER_DAY))

    /**
     * Valid second shift: the first shift ends before midnight, the second starts after it, stays under 24 h, and ends
     * no later than tomorrow's opening (the shifts never overlap).
     */
    private val secondShiftValid: Boolean
        get() {
            val o2 = secondOpenMin
            val c2 = secondCloseMin
            if (o2 == null && c2 == null) return true
            if (o2 == null || c2 == null) return false
            return closeMin < MINUTES_PER_DAY && o2 > closeMin && o2 < MINUTES_PER_DAY &&
                c2 in (o2 + 1)..(o2 + MINUTES_PER_DAY - 1) && c2 <= MINUTES_PER_DAY + openMin
        }

    /** A closed day is always valid. An open day needs 0 ≤ open < 1440 and a close within 24 h after it (24 h only from midnight). */
    val isValid: Boolean
        get() = !open || (firstShiftValid && secondShiftValid)

    /** True when this open day has a (complete) second shift. */
    val hasSecond: Boolean get() = open && secondOpenMin != null && secondCloseMin != null

    fun withoutSecond(): DayHours = copy(secondOpenMin = null, secondCloseMin = null)

    /**
     * Adds a second shift after the first one (2 h gap, 3 h long, trimmed to fit), or returns this day unchanged when
     * the first shift leaves no room for one.
     */
    fun withSecondShift(): DayHours {
        if (!open) return this
        val minStart = (closeMin / SCHEDULE_STEP + 1) * SCHEDULE_STEP // first step strictly after the first shift
        if (minStart > MINUTES_PER_DAY - SCHEDULE_STEP) return this
        val o2 = (((closeMin + 120) / SCHEDULE_STEP) * SCHEDULE_STEP).coerceIn(minStart, MINUTES_PER_DAY - SCHEDULE_STEP)
        val c2 = (o2 + 180).coerceAtMost(MINUTES_PER_DAY + openMin)
        return copy(secondOpenMin = o2, secondCloseMin = c2).takeIf { it.isValid } ?: this
    }

    /** Moves the second shift's opening (must be after the first shift); keeps its closing clock time when that still fits. */
    fun withSecondOpen(newOpen: Int): DayHours {
        val c2 = secondCloseMin ?: return this
        val o2 = newOpen.coerceIn(0, MINUTES_PER_DAY - SCHEDULE_STEP)
        val clock = c2 % MINUTES_PER_DAY
        val kept = if (clock <= o2) clock + MINUTES_PER_DAY else clock
        val fixed = if (kept in (o2 + 1)..(MINUTES_PER_DAY + openMin)) kept else (o2 + 180).coerceAtMost(MINUTES_PER_DAY + openMin)
        return copy(secondOpenMin = o2, secondCloseMin = fixed)
    }

    /** Changes the second shift's closing clock time (0..1439); a time at or before its opening means the next day. */
    fun withSecondCloseOfDay(c: Int): DayHours {
        val o2 = secondOpenMin ?: return this
        val clock = ((c % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return copy(secondCloseMin = if (clock <= o2) clock + MINUTES_PER_DAY else clock)
    }

    /** Opening clock times the picker may offer for the second shift: after the first shift ends. */
    fun secondOpenChoices(): List<Int> = OPEN_TIME_CHOICES.filter { it > closeMin }

    /** Closing clock times the picker may offer for the second shift. */
    fun secondCloseChoices(): List<Int> {
        val o2 = secondOpenMin ?: return emptyList()
        return OPEN_TIME_CHOICES.filter { c ->
            val abs = if (c <= o2) c + MINUTES_PER_DAY else c
            abs > o2 && abs <= MINUTES_PER_DAY + openMin
        }
    }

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
        val moved = copy(openMin = o, closeMin = if (c <= o) c + MINUTES_PER_DAY else c)
        // A second shift that no longer fits after the first one moved is dropped rather than left invalid.
        return if (moved.isValid) moved else moved.withoutSecond()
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
        return WeeklySchedule(days.mapValues { (_, d) -> if (d.open) d.copy(openMin = s.openMin, closeMin = s.closeMin, secondOpenMin = s.secondOpenMin, secondCloseMin = s.secondCloseMin) else d })
    }

    /** Firestore shape: `{"1": {on, from, to[, from2, to2]}, …, "7": {…}}`; `from2`/`to2` only for a day with a second shift. */
    fun toFirestore(): Map<String, Map<String, Any>> =
        days.entries.sortedBy { it.key }.associate { (k, d) ->
            val m = mutableMapOf<String, Any>("on" to d.open, "from" to d.openMin, "to" to d.closeMin)
            if (d.hasSecond) { m["from2"] = d.secondOpenMin!!; m["to2"] = d.secondCloseMin!! }
            k.toString() to m
        }

    /** Opening hours for status checks ("open now"); closed days have no slot. */
    fun toOpeningHours(): OpeningHours =
        OpeningHours(days.filterValues { it.open }.mapValues { (_, d) ->
            listOfNotNull(HoursSlot(d.openMin, d.closeMin), if (d.hasSecond) HoursSlot(d.secondOpenMin!!, d.secondCloseMin!!) else null)
        })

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
        if (d.aroundTheClock) "24 ساعة"
        else "${formatClock(d.openMin)}–${formatClock(d.closeMin)}" +
            if (d.hasSecond) " و${formatClock(d.secondOpenMin!!)}–${formatClock(d.secondCloseMin!!)}" else ""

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
        if (!a.open && !b.open) true else a.open == b.open && a.openMin == b.openMin && a.closeMin == b.closeMin &&
            a.secondOpenMin == b.secondOpenMin && a.secondCloseMin == b.secondCloseMin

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
        // The second shift is optional, but half of one (or a non-number) means the entry is malformed.
        val from2 = entry["from2"]
        val to2 = entry["to2"]
        if ((from2 == null) != (to2 == null)) return null
        val second1 = if (from2 == null) null else (from2 as? Number)?.toInt() ?: return null
        val second2 = if (to2 == null) null else (to2 as? Number)?.toInt() ?: return null
        val d = DayHours(on, from, to, second1, second2)
        if (!d.isValid) return null
        days[day] = d
    }
    return WeeklySchedule(days).takeIf { it.hasOpenDay }
}

/** Compact string form (for saved UI state): "on,from,to[,from2,to2]" per day 1..7 joined by ";". */
fun WeeklySchedule.encode(): String =
    (1..7).joinToString(";") {
        val d = day(it)
        "${if (d.open) 1 else 0},${d.openMin},${d.closeMin}" + if (d.hasSecond) ",${d.secondOpenMin},${d.secondCloseMin}" else ""
    }

/** Inverse of [encode]; null for anything that is not exactly 7 well-formed days. */
fun decodeSchedule(code: String): WeeklySchedule? {
    val parts = code.split(";")
    if (parts.size != 7) return null
    val days = HashMap<Int, DayHours>()
    parts.forEachIndexed { i, p ->
        val f = p.split(",")
        if (f.size != 3 && f.size != 5) return null
        val on = when (f[0]) { "1" -> true; "0" -> false; else -> return null }
        val second = f.size == 5
        days[i + 1] = DayHours(
            on, f[1].toIntOrNull() ?: return null, f[2].toIntOrNull() ?: return null,
            if (second) f[3].toIntOrNull() ?: return null else null,
            if (second) f[4].toIntOrNull() ?: return null else null,
        )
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
