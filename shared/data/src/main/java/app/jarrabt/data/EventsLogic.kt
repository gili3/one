package app.jarrabt.data

import java.util.Calendar
import java.util.TimeZone

/** How far back a started event may still be running and is looked for (multi-day festivals). Older starts are never shown as current. */
const val ONGOING_LOOKBACK_MS = 14L * 24 * 60 * 60 * 1000

/** Candidates fetched per displayed event: finished ones inside the lookback window are dropped after the query. */
const val EVENTS_FETCH_FACTOR = 3L

/**
 * When the event ends: its `endsAt`, or, with none, the end of the day it starts on in [zone].
 * (A start-only event stays visible through its day instead of vanishing the minute it begins.)
 */
fun Event.endMillis(zone: TimeZone): Long = endsAtMillis ?: endOfDayMillis(startsAtMillis, zone)

fun Event.hasEnded(nowMillis: Long, zone: TimeZone): Boolean = endMillis(zone) < nowMillis

private fun endOfDayMillis(millis: Long, zone: TimeZone): Long =
    Calendar.getInstance(zone).apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59); set(Calendar.MILLISECOND, 999)
    }.timeInMillis

/** Events not yet over (running now or still to come), soonest start first, at most [limit]. */
fun currentAndUpcoming(events: List<Event>, nowMillis: Long, zone: TimeZone, limit: Int): List<Event> =
    events.filter { !it.hasEnded(nowMillis, zone) }.sortedBy { it.startsAtMillis }.take(limit)

/** Running right now: started and not yet over (T28 «جارية الآن»). */
fun Event.isOngoing(nowMillis: Long, zone: TimeZone): Boolean = startsAtMillis <= nowMillis && !hasEnded(nowMillis, zone)

/** [events] split into those running at [nowMillis] and those still to come, each keeping its order. */
fun splitOngoing(events: List<Event>, nowMillis: Long, zone: TimeZone): Pair<List<Event>, List<Event>> =
    events.partition { it.isOngoing(nowMillis, zone) }.let { (running, rest) -> featuredFirst(running) to featuredFirst(rest.filter { it.startsAtMillis > nowMillis }) }

/** T28-4: highlighted events first; the sort is stable, so each group keeps its existing (chronological) order. */
fun featuredFirst(events: List<Event>): List<Event> = events.sortedByDescending { it.featured }

/** The count shown next to the interest button: the server count, adjusted by this user's own change not yet reflected in it. */
fun shownInterestedCount(serverCount: Int, wasInterestedAtLoad: Boolean, interestedNow: Boolean): Int =
    (serverCount + (if (interestedNow) 1 else 0) - (if (wasInterestedAtLoad) 1 else 0)).coerceAtLeast(0)
