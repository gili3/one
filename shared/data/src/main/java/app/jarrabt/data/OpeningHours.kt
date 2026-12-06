package app.jarrabt.data

import java.util.Calendar
import java.util.TimeZone

// Pure Kotlin (no Android types) so it is unit-tested on the JVM.
// Places saved from the structured editor carry a `schedule` (see WeeklySchedule.kt); older places only have the
// free text `Place.workingHours`, so this parser stays for them and is deliberately conservative: text it cannot read with confidence yields `null` / [OpenStatus.Unknown]
// instead of a guess. A wrong "open now" is worse than no label.

/** One opening interval in minutes from midnight; [closeMin] is above 1440 when the interval runs past midnight. */
data class HoursSlot(val openMin: Int, val closeMin: Int)

sealed interface OpenStatus {
    /** [closesAtMin] is the closing minute of the day (0..1439); null when open around the clock. */
    data class Open(val closesAtMin: Int?) : OpenStatus
    object Closed : OpenStatus
    /** No hours, or hours the parser could not read with confidence. */
    object Unknown : OpenStatus
}

/** Weekly schedule keyed by [Calendar.DAY_OF_WEEK] (1 = Sunday … 7 = Saturday). A day with no slot is closed. */
class OpeningHours internal constructor(private val slots: Map<Int, List<HoursSlot>>) {

    private val aroundTheClock: Boolean =
        (1..7).all { d -> slots[d].orEmpty().let { it.size == 1 && it[0].openMin == 0 && it[0].closeMin >= MINUTES_PER_DAY } }

    fun statusAt(nowMillis: Long, zone: TimeZone): OpenStatus {
        if (aroundTheClock) return OpenStatus.Open(null)
        val cal = Calendar.getInstance(zone).apply { timeInMillis = nowMillis }
        val day = cal.get(Calendar.DAY_OF_WEEK)
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val yesterday = if (day == Calendar.SUNDAY) Calendar.SATURDAY else day - 1

        // An interval from yesterday that runs past midnight still covers the early hours of today.
        slots[yesterday].orEmpty()
            .firstOrNull { it.closeMin > MINUTES_PER_DAY && minute < it.closeMin - MINUTES_PER_DAY }
            ?.let { return OpenStatus.Open((it.closeMin - MINUTES_PER_DAY) % MINUTES_PER_DAY) }

        val tomorrow = if (day == Calendar.SATURDAY) Calendar.SUNDAY else day + 1
        slots[day].orEmpty()
            .firstOrNull { minute >= it.openMin && minute < it.closeMin }
            ?.let {
                // A whole day followed by another whole day has no closing time to show; before a closed day it closes at midnight.
                if (isWholeDay(it) && slots[tomorrow].orEmpty().any(::isWholeDay)) return OpenStatus.Open(null)
                return OpenStatus.Open(it.closeMin % MINUTES_PER_DAY)
            }

        return OpenStatus.Closed
    }

    private fun isWholeDay(slot: HoursSlot) = slot.openMin == 0 && slot.closeMin >= MINUTES_PER_DAY

    companion object {
        const val MINUTES_PER_DAY = 1440
    }
}

/** "11 م", "9:30 ص", "12 ص" for a minute of the day. ASCII digits, Arabic am/pm markers. */
fun formatClock(minuteOfDay: Int): String {
    val m = ((minuteOfDay % OpeningHours.MINUTES_PER_DAY) + OpeningHours.MINUTES_PER_DAY) % OpeningHours.MINUTES_PER_DAY
    val h24 = m / 60
    val min = m % 60
    val marker = if (h24 < 12) "ص" else "م"
    val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return if (min == 0) "$h12 $marker" else "$h12:${min.toString().padStart(2, '0')} $marker"
}

/** Status of a place's free-text hours right now; [OpenStatus.Unknown] when blank or unreadable. */
fun openStatusOf(workingHours: String, nowMillis: Long, zone: TimeZone): OpenStatus =
    parseOpeningHours(workingHours)?.statusAt(nowMillis, zone) ?: OpenStatus.Unknown

private val ALL_DAYS = (1..7).toSet()

// Keys are the normalized forms (see normalizeArabic): alef variants folded, ة → ه.
private val DAY_NUMBER = mapOf(
    "احد" to Calendar.SUNDAY,
    "اثنين" to Calendar.MONDAY,
    "ثلاثاء" to Calendar.TUESDAY,
    "اربعاء" to Calendar.WEDNESDAY,
    "خميس" to Calendar.THURSDAY,
    "جمعه" to Calendar.FRIDAY,
    "سبت" to Calendar.SATURDAY,
)
private val DAY_NAME = Regex("ال(احد|اثنين|ثلاثاء|اربعاء|خميس|جمعه|سبت)")
private val DAY_RANGE_SEPARATOR = Regex("^\\s*(?:-|–|—|الي|to)\\s*$")
private val EVERY_DAY = Regex("يوميا|كل يوم|كل الايام|طوال الاسبوع|7 ايام")
private val ROUND_THE_CLOCK = Regex("24 ساعه|24/7|24 hours|طوال اليوم|علي مدار الساعه")
private val SEGMENT_SEPARATOR = Regex("[\\n;؛|،,]+")

// Marker is optional; the lookahead stops "م" from being read as the first letter of a longer word (e.g. "مغلق").
private const val MARKER = "(?:\\s*(صباحا|مساء|ظهرا|ليلا|ص|م|am|pm)(?!\\p{L}))?"
// Groups: 1 hour, 2 minutes, 3 marker (start) · 4 hour, 5 minutes, 6 marker (end).
private val TIME_RANGE = Regex(
    "(\\d{1,2})(?::(\\d{2}))?$MARKER\\s*(?:-|–|—|الي|to)\\s*(\\d{1,2})(?::(\\d{2}))?$MARKER",
)

/** Parses text such as "السبت–الخميس 9ص–10م، الجمعة 2م–10م" or "يومياً 6م–2ص"; null when nothing can be read for sure. */
fun parseOpeningHours(text: String): OpeningHours? {
    val normalized = normalizeArabic(text)
    if (normalized.isEmpty()) return null

    val byDay = HashMap<Int, MutableList<HoursSlot>>()
    val closedDays = HashSet<Int>()

    for (segment in SEGMENT_SEPARATOR.split(normalized).map { it.trim() }.filter { it.isNotEmpty() }) {
        val ranges = TIME_RANGE.findAll(segment).toList()
        when {
            ranges.isNotEmpty() -> {
                val days = parseDays(segment.substring(0, ranges.first().range.first)) ?: ALL_DAYS
                for (r in ranges) {
                    val slot = toSlot(r) ?: continue
                    days.forEach { d -> byDay.getOrPut(d) { mutableListOf() }.add(slot) }
                }
            }
            ROUND_THE_CLOCK.containsMatchIn(segment) -> {
                val days = parseDays(segment) ?: ALL_DAYS
                days.forEach { d -> byDay.getOrPut(d) { mutableListOf() }.add(HoursSlot(0, OpeningHours.MINUTES_PER_DAY)) }
            }
            segment.contains("مغلق") -> parseDays(segment)?.let { closedDays.addAll(it) }
        }
    }
    closedDays.forEach { byDay.remove(it) }
    if (byDay.isEmpty()) return null
    return OpeningHours(byDay.mapValues { (_, v) -> v.sortedBy { it.openMin } })
}

private fun parseDays(spec: String): Set<Int>? {
    if (EVERY_DAY.containsMatchIn(spec)) return ALL_DAYS
    val found = DAY_NAME.findAll(spec).toList()
    if (found.isEmpty()) return null
    val out = LinkedHashSet<Int>()
    var i = 0
    while (i < found.size) {
        val from = DAY_NUMBER.getValue(found[i].groupValues[1])
        val next = found.getOrNull(i + 1)
        val between = if (next != null) spec.substring(found[i].range.last + 1, next.range.first) else null
        if (next != null && between != null && DAY_RANGE_SEPARATOR.matches(between)) {
            val to = DAY_NUMBER.getValue(next.groupValues[1])
            var d = from
            while (true) { // circular: السبت–الخميس runs Sat, Sun, … Thu
                out.add(d)
                if (d == to) break
                d = if (d == Calendar.SATURDAY) Calendar.SUNDAY else d + 1
            }
            i += 2
        } else {
            out.add(from)
            i += 1
        }
    }
    return out
}

private fun toSlot(m: MatchResult): HoursSlot? {
    val g = m.groupValues
    val h1 = g[1].toInt()
    val min1 = if (g[2].isEmpty()) 0 else g[2].toInt()
    val h2 = g[4].toInt()
    val min2 = if (g[5].isEmpty()) 0 else g[5].toInt()
    if (min1 > 59 || min2 > 59 || h1 > 24 || h2 > 24) return null
    if (h2 == 24 && min2 != 0) return null

    val open: Int
    var close: Int
    if (g[3].isEmpty() && g[6].isEmpty()) {
        // No am/pm at all: only trust 24-hour notation ("09:00–22:00"); "9–10" is ambiguous.
        if (!(h1 > 12 || h2 > 12 || h1 == 0)) return null
        open = h1 * 60 + min1
        close = h2 * 60 + min2
    } else {
        // Both markers are required; "9–10م" could mean either 9 am or 9 pm, so it is left unknown.
        if (g[3].isEmpty() || g[6].isEmpty()) return null
        val pm1 = isPm(g[3], h1)
        val pm2 = isPm(g[6], h2)
        open = to24(h1, min1, pm1) ?: return null
        close = to24(h2, min2, pm2) ?: return null
        // "4م–12م": a closing 12 pm after an afternoon opening means midnight, not noon.
        if (h2 == 12 && pm2 && open > 12 * 60) close = OpeningHours.MINUTES_PER_DAY
    }
    if (open == close) return null
    if (close < open) close += OpeningHours.MINUTES_PER_DAY // runs past midnight
    return HoursSlot(open, close)
}

private fun isPm(marker: String, hour: Int): Boolean = when (marker) {
    "م", "مساء", "ظهرا", "pm" -> true
    "ليلا" -> hour != 12 // "12 ليلا" is midnight
    else -> false
}

private fun to24(hour: Int, minute: Int, pm: Boolean): Int? {
    if (hour !in 1..12) return null
    return ((hour % 12) + if (pm) 12 else 0) * 60 + minute
}
