package app.jarrabt.data

/**
 * edit.md §4 / §9: ONE like state per experience id, read by every screen (home cards, place page, experience detail), so a like made
 * on one of them is on all of them when you go back. This file is the pure part (no Android, no Firebase): the rules of the state.
 * The app keeps one [Map] of [LikeEntry] in `LikeStore` (user-app) and runs these functions on it.
 */

/** How long a locally known count is trusted over the count a screen got from the server (the like trigger needs a moment, and a card may hold an old snapshot). */
const val LIKE_COUNT_TRUST_MS = 15 * 60 * 1000L

/**
 * [liked] is whether I like it. [count] is the absolute count I last made (null = only [liked] is known, the screen's own count applies).
 * While [pending] the write is on its way; [prevLiked] / [prevCount] are what to go back to if it fails.
 */
data class LikeEntry(
    val liked: Boolean,
    val count: Long? = null,
    val pending: Boolean = false,
    val touchedAtMillis: Long = 0L,
    val prevLiked: Boolean = false,
    val prevCount: Long? = null,
)

/** The result of [likeBegin]: the new state and the liked value that must now be written to the server. */
data class LikeBegin(val book: Map<String, LikeEntry>, val target: Boolean)

/** The count to show: my own absolute count while it is fresh (or still being written), otherwise what the screen's server data says. */
fun likeShownCount(entry: LikeEntry?, serverCount: Long, nowMillis: Long): Long {
    if (entry == null) return serverCount.coerceAtLeast(0L)
    val own = entry.count
    return if (own != null && (entry.pending || nowMillis - entry.touchedAtMillis < LIKE_COUNT_TRUST_MS)) own.coerceAtLeast(0L) else serverCount.coerceAtLeast(0L)
}

/** Whether I like it, as far as known; false when nothing is known yet. */
fun likeIsLiked(entry: LikeEntry?): Boolean = entry?.liked ?: false

/** The first load of the liked flag: it never overrides a toggle already made, and it keeps a known count. */
fun likeLoaded(book: Map<String, LikeEntry>, id: String, liked: Boolean): Map<String, LikeEntry> {
    val old = book[id]
    return if (old == null) book + (id to LikeEntry(liked = liked)) else if (old.pending) book else book + (id to old.copy(liked = liked))
}

/**
 * The user taps: flips [liked] at once with the count moved by one, and remembers how to go back. Null while a write for this id is
 * still running (a second tap is ignored, so there is never more than one write in flight per experience).
 * [serverCount] is the count the tapped screen shows now.
 */
fun likeBegin(book: Map<String, LikeEntry>, id: String, serverCount: Long, nowMillis: Long): LikeBegin? {
    val old = book[id]
    if (old != null && old.pending) return null
    val wasLiked = likeIsLiked(old)
    val base = likeShownCount(old, serverCount, nowMillis)
    val target = !wasLiked
    val next = LikeEntry(
        liked = target, count = (base + if (target) 1 else -1).coerceAtLeast(0L), pending = true,
        touchedAtMillis = nowMillis, prevLiked = wasLiked, prevCount = old?.count,
    )
    return LikeBegin(book + (id to next), target)
}

/** The server accepted the write. */
fun likeCommitted(book: Map<String, LikeEntry>, id: String, nowMillis: Long): Map<String, LikeEntry> {
    val e = book[id] ?: return book
    return book + (id to e.copy(pending = false, touchedAtMillis = nowMillis, prevCount = null))
}

/** The write failed: back to what it was before the tap. */
fun likeRolledBack(book: Map<String, LikeEntry>, id: String, nowMillis: Long): Map<String, LikeEntry> {
    val e = book[id] ?: return book
    return book + (id to LikeEntry(liked = e.prevLiked, count = e.prevCount, pending = false, touchedAtMillis = nowMillis))
}
