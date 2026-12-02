package app.jarrabt.data

import java.util.Locale
import java.util.TimeZone

// Search over an in-memory list of one city's places (see SearchViewModel). Firestore has no full-text search;
// the previous name-prefix query could not match "الحديقة" inside "مقهى الحديقة" nor ignore alef/ya/ta-marbuta variants.

/** Folds spelling variants so "أحمد" finds "احمد" and "مقهى" finds "مقهي": diacritics and tatweel removed, alef/ya/ta-marbuta unified, digits → ASCII. */
fun normalizeArabic(input: String): String {
    val sb = StringBuilder(input.length)
    for (ch in input.lowercase(Locale.ROOT)) {
        when (ch) {
            in '\u064B'..'\u065F', '\u0670', '\u0640' -> Unit
            'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
            'ى', 'ئ' -> sb.append('ي')
            'ؤ' -> sb.append('و')
            'ة' -> sb.append('ه')
            in '\u0660'..'\u0669' -> sb.append('0' + (ch - '\u0660'))
            in '\u06F0'..'\u06F9' -> sb.append('0' + (ch - '\u06F0'))
            else -> sb.append(ch)
        }
    }
    return sb.toString().trim().replace(Regex("\\s+"), " ")
}

enum class SearchSort { TOP, NEAREST }

data class SearchFilters(
    val categoryId: String? = null,
    val openNow: Boolean = false,
    val sort: SearchSort = SearchSort.TOP,
)

/** A place prepared once (normalized text, parsed hours) so each keystroke only does cheap comparisons. */
class SearchPlace internal constructor(
    val place: Place,
    val categoryName: String,
    internal val hours: OpeningHours?,
    internal val nameNorm: String,
    internal val haystack: String,
)

fun searchPlaceOf(place: Place, categoryName: String): SearchPlace {
    val name = normalizeArabic(place.name)
    return SearchPlace(
        place = place,
        categoryName = categoryName,
        hours = parseOpeningHours(place.workingHours),
        nameNorm = name,
        haystack = listOf(name, categoryName, place.address, place.description).joinToString(" ") { normalizeArabic(it) },
    )
}

data class SearchHit(val place: Place, val categoryName: String, val distanceM: Double?, val status: OpenStatus)

/** (0,0) is how an unset location is stored. */
fun Place.hasCoordinates(): Boolean = !(lat == 0.0 && lng == 0.0)

/**
 * Filters, ranks and sorts [candidates].
 * Query: every word must appear in the name, category, address or description. Name matches rank first
 * (starts-with, then contains), then the chosen sort decides. [origin] (lat, lng) enables distances and
 * [SearchSort.NEAREST]; places without coordinates have no distance and sort last.
 */
fun searchPlaces(
    candidates: List<SearchPlace>,
    query: String,
    filters: SearchFilters,
    origin: Pair<Double, Double>?,
    nowMillis: Long,
    zone: TimeZone,
): List<SearchHit> {
    val tokens = normalizeArabic(query).split(' ').filter { it.isNotEmpty() }
    val phrase = tokens.joinToString(" ")

    class Scored(val hit: SearchHit, val rank: Int)

    val scored = ArrayList<Scored>()
    for (c in candidates) {
        val p = c.place
        if (filters.categoryId != null && p.categoryId != filters.categoryId) continue
        var rank = 0
        if (tokens.isNotEmpty()) {
            if (!tokens.all { c.haystack.contains(it) }) continue
            rank = when {
                c.nameNorm.startsWith(phrase) -> 3
                tokens.all { c.nameNorm.contains(it) } -> 2
                else -> 1
            }
        }
        val status = c.hours?.statusAt(nowMillis, zone) ?: OpenStatus.Unknown
        if (filters.openNow && status !is OpenStatus.Open) continue
        val distance = if (origin != null && p.hasCoordinates()) Geohash.distanceMeters(origin.first, origin.second, p.lat, p.lng) else null
        scored.add(Scored(SearchHit(p, c.categoryName, distance, status), rank))
    }

    val byRating = compareByDescending<SearchHit> { it.place.ratingAvg }
        .thenByDescending { it.place.ratingCount }
        .thenBy { it.place.name }
    val bySort: Comparator<SearchHit> = when (filters.sort) {
        SearchSort.TOP -> byRating
        SearchSort.NEAREST -> Comparator<SearchHit> { a, b ->
            val da = a.distanceM
            val db = b.distanceM
            when {
                da != null && db != null -> if (da != db) da.compareTo(db) else byRating.compare(a, b)
                da != null -> -1
                db != null -> 1
                else -> byRating.compare(a, b)
            }
        }
    }
    return scored
        .sortedWith(Comparator<Scored> { a, b -> if (a.rank != b.rank) b.rank.compareTo(a.rank) else bySort.compare(a.hit, b.hit) })
        .map { it.hit }
}

/** Event text match: every word of [query] must appear in the title, place name, location or description. Blank query matches all. */
fun Event.matchesQuery(query: String): Boolean {
    val tokens = normalizeArabic(query).split(' ').filter { it.isNotEmpty() }
    if (tokens.isEmpty()) return true
    val hay = listOf(title, placeName, locationText, description).joinToString(" ") { normalizeArabic(it) }
    return tokens.all { hay.contains(it) }
}
