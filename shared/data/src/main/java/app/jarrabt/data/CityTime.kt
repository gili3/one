package app.jarrabt.data

import java.util.TimeZone

// Pure Kotlin so it is unit-tested on the JVM. "Open now" and event times are wall-clock times of the PLACE's city, not of the phone:
// a visitor abroad (or an admin in another country) must see Khartoum's hours as Khartoum's clock says (T30).

private val KNOWN_ZONE_IDS: Set<String> by lazy { TimeZone.getAvailableIDs().toSet() }

/** True for an IANA id the runtime knows ("Africa/Khartoum"). [TimeZone.getTimeZone] silently turns any unknown id into GMT, so it is checked against the list instead. */
fun isKnownTimeZone(id: String): Boolean = id.isNotBlank() && id in KNOWN_ZONE_IDS

/** What an admin typed in the city form: the trimmed id when known, null when blank or unknown (nothing is saved by guesswork). */
fun parseTimeZoneId(input: String): String? = input.trim().takeIf { isKnownTimeZone(it) }

/**
 * The zone of [cityId]: its `timeZone` when set and known, otherwise [fallback] (the device zone, which is what the apps used before T30,
 * so cities without a zone behave exactly as they did). A city that is missing from [cities] also falls back.
 */
fun zoneForCity(cities: List<Taxon>, cityId: String?, fallback: TimeZone = TimeZone.getDefault()): TimeZone {
    val id = cities.firstOrNull { it.id == cityId }?.timeZone.orEmpty()
    return if (isKnownTimeZone(id)) TimeZone.getTimeZone(id) else fallback
}
