package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

/** Names and avatars of rating authors change rarely; one read per user per ten minutes is enough for the lines of a feed. */
private val authorCache = TtlCache<String, Pair<String, String?>>(ttlMs = 10 * 60_000L)

/** Items of one page plus whether more exist. */
data class PlaceFeedPage(val items: List<PlaceFeedItem>, val endReached: Boolean)

/**
 * edit.md §8 `GET /places/{id}/feed?filter=all|media|ratings&cursor=`. One session per (place, filter): it holds the two cursors, so a
 * post that arrives while the user scrolls never repeats or skips an item (cursor paging instead of page numbers).
 */
class PlaceFeedSession(val placeId: String, val filter: PlaceFeedFilter) {
    internal var state = FeedMergeState<Any>(
        // A filter that does not use a source marks it finished from the start, so it never blocks the merge.
        endA = filter == PlaceFeedFilter.RATINGS, endB = filter == PlaceFeedFilter.MEDIA,
    )
    internal var experienceCursor: DocumentSnapshot? = null
    internal var ratingCursor: DocumentSnapshot? = null
    internal val knownRatings = HashMap<String, RatingEntry>()
    val finished: Boolean get() = state.finished
}

class PlaceFeedRepository(
    private val experiences: ExperiencesRepository,
    private val ratings: RatingsRepository,
    private val db: FirebaseFirestore,
) {
    constructor() : this(ExperiencesRepository(), RatingsRepository(), FirebaseFirestore.getInstance())

    /**
     * Reads until at least [minItems] items can be shown (or both sources end). Source A is `experiences`, source B is `ratings`.
     * Throws on a failed read; the session keeps its state, so calling again retries the same step.
     */
    suspend fun next(session: PlaceFeedSession, minItems: Int = 12): PlaceFeedPage {
        val out = ArrayList<Any>()
        var rounds = 0
        while (out.size < minItems && !session.state.finished && rounds++ < MAX_ROUNDS) {
            readRound(session)
            val (emit, rest) = drainMerged(session.state, this::keyOfRaw)
            session.state = rest
            out.addAll(emit)
        }
        return PlaceFeedPage(enrich(session, out), session.state.finished)
    }

    private suspend fun readRound(s: PlaceFeedSession) = coroutineScope {
        val st = s.state
        val a = if (!st.endA) async { experiences.forPlace(s.placeId, s.experienceCursor) } else null
        val b = if (!st.endB) async { ratings.forPlace(s.placeId, s.ratingCursor) } else null
        val ap = a?.await()
        val bp = b?.await()
        var next = st
        if (ap != null) {
            s.experienceCursor = ap.cursor ?: s.experienceCursor
            val items = if (s.filter == PlaceFeedFilter.MEDIA) ap.items.filter { it.hasMedia() } else ap.items
            // The oldest key read counts even when the filter dropped that item, otherwise the merge would wait for it forever.
            val last = ap.items.lastOrNull()?.let { FeedKey(it.createdAtMillis, it.id) } ?: st.lastA
            next = next.copy(bufferA = next.bufferA + items, endA = ap.endReached, lastA = last)
        }
        if (bp != null) {
            s.ratingCursor = bp.cursor ?: s.ratingCursor
            bp.items.forEach { r -> s.knownRatings[r.id] = r }
            val last = bp.items.lastOrNull()?.let { FeedKey(it.createdAtMillis, it.id) } ?: st.lastB
            next = next.copy(bufferB = next.bufferB + bp.items, endB = bp.endReached, lastB = last)
        }
        s.state = next
    }

    private fun keyOfRaw(x: Any): FeedKey = when (x) {
        is Experience -> FeedKey(x.createdAtMillis, x.id)
        is RatingEntry -> FeedKey(x.createdAtMillis, x.id)
        else -> error("unexpected feed element")
    }

    /** Stars for experience cards come from `ratings` (§3.3), names and avatars for rating lines from `users`. */
    private suspend fun enrich(s: PlaceFeedSession, raw: List<Any>): List<PlaceFeedItem> {
        val cards = raw.filterIsInstance<Experience>()
        val missing = cards.map { it.id }.filter { it !in s.knownRatings }
        if (missing.isNotEmpty()) s.knownRatings.putAll(ratings.byIds(missing))
        val authors = authors(raw.filterIsInstance<RatingEntry>().map { it.userId })
        return raw.map { x ->
            when (x) {
                is Experience -> PlaceFeedItem.ExperienceItem(x, s.knownRatings[x.id]?.stars)
                is RatingEntry -> authors.getValue(x.userId).let { (name, avatar) -> PlaceFeedItem.RatingItem(x, name, avatar) }
                else -> error("unexpected feed element")
            }
        }
    }

    private suspend fun authors(uids: List<String>): Map<String, Pair<String, String?>> = coroutineScope {
        uids.distinct().map { uid ->
            async {
                val cached = authorCache.get(uid)
                if (cached != null) uid to cached else {
                    val d = db.collection("users").document(uid).get().await()
                    val v = (d.getString("displayName").orEmpty()) to reviewedAvatarUrl(d.getString("photoUrl").orEmpty(), d.getString("avatarReviewed").orEmpty())
                    if (d.exists()) authorCache.put(uid, v)
                    uid to v
                }
            }
        }.awaitAll().toMap().withDefault { "" to null }
    }

    private companion object { const val MAX_ROUNDS = 5 }
}
