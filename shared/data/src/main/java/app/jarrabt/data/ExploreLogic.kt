package app.jarrabt.data

/**
 * edit.md §5: the Explore feed. The order of «الأكثر إعجاباً» is computed on the server every 10 minutes (the `refreshExplore` function:
 * likes of the last 30 days, suspicious likes left out, one slot in five reserved for the last 48 hours) and stored in `explore/top`;
 * the app reads that list and then the experiences it names. These are the rules the app itself applies.
 */
enum class ExploreSort { TOP, LATEST }

/** How many characters of text count as «enough content» without a photo (mirrors `EXPLORE.minTextChars` in the function). */
const val EXPLORE_MIN_TEXT_CHARS = 20

/** The server list is a snapshot: an item can have been rejected, hidden or deleted since. This is the check at the moment of display (§5.4). */
fun Experience.isExploreEligible(): Boolean =
    status == "approved" && (hasPhoto() || text.trim().length >= EXPLORE_MIN_TEXT_CHARS)

/**
 * §5.3: when the ranked list is shorter than the screen needs (for example before the first server run), the newest experiences follow it,
 * without repeating one that is already there. Order inside each part is kept.
 */
fun mergeWithLatest(ranked: List<Experience>, latest: List<Experience>): List<Experience> {
    val seen = ranked.mapTo(HashSet()) { it.id }
    return ranked + latest.filter { seen.add(it.id) }
}

/** The slice of the stored id list for one page, and where the next one starts (null at the end). */
data class ExploreSlice(val ids: List<String>, val next: Int?)

fun exploreSlice(ids: List<String>, offset: Int, size: Int): ExploreSlice {
    val from = offset.coerceIn(0, ids.size)
    val to = (from + size).coerceAtMost(ids.size)
    return ExploreSlice(ids.subList(from, to), if (to >= ids.size) null else to)
}
