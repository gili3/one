package app.jarrabt.data

/** Recent searches kept per account on the device (batch 5). */
const val SEARCH_HISTORY_MAX = 8

/** Shortest query worth remembering: a single letter is only a step on the way to a real search. */
const val SEARCH_HISTORY_MIN_CHARS = 2

/** Longest query kept; longer text is cut (a pasted paragraph is not a search). */
const val SEARCH_HISTORY_MAX_CHARS = 60

/** Whitespace collapsed to single spaces, trimmed and cut; the form a query is stored and compared in. */
fun normalizeSearchQuery(q: String): String = q.trim().replace(Regex("\\s+"), " ").take(SEARCH_HISTORY_MAX_CHARS).trim()

/**
 * Puts [query] first in [history]: an equal entry (ignoring case) moves up instead of being repeated, the list is cut to
 * [SEARCH_HISTORY_MAX], and a query that is too short is ignored.
 */
fun addToSearchHistory(history: List<String>, query: String): List<String> {
    val q = normalizeSearchQuery(query)
    if (q.length < SEARCH_HISTORY_MIN_CHARS) return history
    return (listOf(q) + history.filterNot { it.equals(q, ignoreCase = true) }).take(SEARCH_HISTORY_MAX)
}

fun removeFromSearchHistory(history: List<String>, query: String): List<String> =
    history.filterNot { it.equals(query, ignoreCase = true) }

/** One entry per line: a query never contains a line break (normalizing turned them into spaces). */
fun encodeSearchHistory(history: List<String>): String = history.joinToString("\n")

/** Reads what [encodeSearchHistory] wrote, re-normalizing every line and dropping blanks, duplicates and the excess. */
fun decodeSearchHistory(raw: String?): List<String> =
    raw.orEmpty().lines().map(::normalizeSearchQuery).filter { it.length >= SEARCH_HISTORY_MIN_CHARS }
        .fold(emptyList<String>()) { acc, q -> if (acc.any { it.equals(q, ignoreCase = true) }) acc else acc + q }
        .take(SEARCH_HISTORY_MAX)
