package app.jarrabt.data

/** Page size of the admin review queues and the places list. */
const val QUEUE_PAGE_SIZE = 30L

/**
 * Review queues show the oldest item first, so a busy queue never hides what has waited longest (a newest-first list with a cap
 * does). Only the waiting queues work this way; finished states (published, rejected, hidden, handled) read as history, newest first.
 */
fun experiencesOldestFirst(status: String): Boolean = status == "pending"

fun reportsOldestFirst(filter: ReportFilter): Boolean = filter == ReportFilter.OPEN

/** A page is the last one when the server returned fewer items than asked for. */
fun isLastPage(returned: Int, pageSize: Long): Boolean = returned < pageSize

/**
 * Appends a freshly loaded page, dropping items already shown: while a queue is paged an item can be decided elsewhere and a
 * boundary item can be returned twice. Order of [current] is kept.
 */
fun <T> mergePage(current: List<T>, page: List<T>, id: (T) -> String): List<T> {
    val seen = current.mapTo(HashSet()) { id(it) }
    return current + page.filter { seen.add(id(it)) }
}

/** Thrown when a place was saved by someone else after the form was opened; nothing is written in that case. */
class PlaceConflictException : Exception("place changed after the form was opened")

/** The version the form was opened on no longer matches the stored one (`updatedAt` seconds + nanoseconds; 0/0 = never stamped). */
fun isStaleEdit(expectedSeconds: Long, expectedNanos: Int, currentSeconds: Long, currentNanos: Int): Boolean =
    expectedSeconds != currentSeconds || expectedNanos != currentNanos
