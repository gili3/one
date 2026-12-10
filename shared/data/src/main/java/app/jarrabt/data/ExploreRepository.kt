package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

/** edit.md §5.5: the stored ranking is kept for ten minutes, matching the server's refresh. */
private val rankingCache = TtlCache<String, List<String>>(ttlMs = 10 * 60_000L)
private const val RANKING_KEY = "top"

/** One page of Explore. [next] is where to continue (an offset into the ranking, or a feed cursor); [endReached] when nothing follows. */
data class ExplorePage(val items: List<Experience>, val nextOffset: Int?, val cursor: DocumentSnapshot?, val endReached: Boolean)

class ExploreRepository(private val db: FirebaseFirestore, private val experiences: ExperiencesRepository) {
    constructor() : this(FirebaseFirestore.getInstance(), ExperiencesRepository())

    /** Drops the cached ranking (pull to refresh). */
    fun invalidate() = rankingCache.clear()

    /** The stored order (`explore/top`), or null when the server has not written one yet. Cached for ten minutes. */
    suspend fun ranking(): List<String>? {
        rankingCache.get(RANKING_KEY)?.let { return it }
        val doc = db.collection("explore").document("top").get().await()
        val ids = (doc.get("ids") as? List<*>)?.filterIsInstance<String>()
        if (ids.isNullOrEmpty()) return null
        rankingCache.put(RANKING_KEY, ids)
        return ids
    }

    /**
     * «الأكثر إعجاباً»: the next [size] ids of the stored ranking, read as experiences. Items that are no longer eligible are dropped
     * (§5.4). With no stored ranking the newest experiences are shown instead, so the screen is never empty (§5.3).
     */
    suspend fun top(offset: Int, cursor: DocumentSnapshot?, size: Int = 20): ExplorePage {
        val ids = ranking() ?: return latest(cursor)
        val slice = exploreSlice(ids, offset, size)
        val items = coroutineScope {
            slice.ids.map { id -> async { runCatching { experiences.get(id) }.getOrNull() } }.awaitAll()
        }.filterNotNull().filter { it.isExploreEligible() }
        return ExplorePage(items, slice.next, null, slice.next == null)
    }

    /** «الأحدث»: approved experiences, newest first, paged by cursor. */
    suspend fun latest(cursor: DocumentSnapshot?): ExplorePage {
        val page = experiences.feed(top = false, cursor = cursor)
        return ExplorePage(page.items.filter { it.isExploreEligible() }, null, page.cursor, page.endReached)
    }
}
