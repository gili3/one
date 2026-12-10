package app.jarrabt.data

/**
 * edit.md §3.2 / §8: the unified feed of a place page, merging two collections that stay separate in the database:
 * `experiences` (cards) and `ratings` (compact lines), newest first. Pure rules, unit-tested; the reads are in [PlaceFeedRepository].
 */
enum class PlaceFeedFilter {
    /** Experiences and rating lines mixed. */
    ALL,
    /** Experiences that carry a photo or a video (no rating lines). */
    MEDIA,
    /** Rating lines only. */
    RATINGS,
}

/** A user's star rating of a place (`ratings/{placeId}_{uid}`), as read for the feed. */
data class RatingEntry(val id: String, val userId: String, val placeId: String, val stars: Int, val createdAtMillis: Long)

/** One element of the feed; [type] is the `"experience" | "rating"` of the API contract (§8). */
sealed interface PlaceFeedItem {
    val id: String
    val createdAtMillis: Long
    val type: String
    /** Unique across both kinds (an experience and a rating of the same user and place share one document id). */
    val key: String get() = "$type:$id"

    /** [stars] come from the user's `ratings` document for the same user and place (§3.3), null when they have none. */
    data class ExperienceItem(val experience: Experience, val stars: Int?) : PlaceFeedItem {
        override val id get() = experience.id
        override val createdAtMillis get() = experience.createdAtMillis
        override val type get() = "experience"
    }

    data class RatingItem(val rating: RatingEntry, val userName: String, val avatarUrl: String?) : PlaceFeedItem {
        override val id get() = rating.id
        override val createdAtMillis get() = rating.createdAtMillis
        override val type get() = "rating"
    }
}

/** An experience counts as media when it has at least one photo or video (§3.2 filter «صور»). */
fun Experience.hasMedia(): Boolean = photos.any { it.isNotBlank() } || videos.any { it.isNotBlank() }

/** Ordering key of the feed: newest first by `createdAt`, ties by id so the order is total and a cursor never skips or repeats (§8). */
data class FeedKey(val createdAtMillis: Long, val id: String)

/** Sorts newest first: negative when [a] comes before [b]. */
fun compareFeedKeys(a: FeedKey, b: FeedKey): Int {
    val byTime = b.createdAtMillis.compareTo(a.createdAtMillis)
    return if (byTime != 0) byTime else b.id.compareTo(a.id)
}

/**
 * Merge state of two newest-first sources A and B. Each read brings a page of each source; an item may only be shown once no source
 * that still has more could hold something newer, otherwise an older item would be shown before a newer one that has not been read yet.
 */
data class FeedMergeState<T>(
    val bufferA: List<T> = emptyList(),
    val bufferB: List<T> = emptyList(),
    val endA: Boolean = false,
    val endB: Boolean = false,
    /** Oldest key read so far from each source (null before the first read). */
    val lastA: FeedKey? = null,
    val lastB: FeedKey? = null,
) {
    val finished: Boolean get() = endA && endB && bufferA.isEmpty() && bufferB.isEmpty()
}

/**
 * Items that can be shown now, in order, and the state without them. A source that has more but was never read blocks everything;
 * a finished source blocks nothing. When both are finished the whole buffer is released.
 */
fun <T> drainMerged(state: FeedMergeState<T>, keyOf: (T) -> FeedKey): Pair<List<T>, FeedMergeState<T>> {
    val all = (state.bufferA + state.bufferB).sortedWith { x, y -> compareFeedKeys(keyOf(x), keyOf(y)) }
    val blockers = buildList {
        if (!state.endA) add(state.lastA)
        if (!state.endB) add(state.lastB)
    }
    if (blockers.any { it == null }) return emptyList<T>() to state
    // Safe = at least as new as the newest "oldest key read" of a source that may hold more.
    val boundary = blockers.filterNotNull().minWithOrNull { x, y -> compareFeedKeys(x, y) }
    val (emit, keep) = if (boundary == null) all to emptyList() else all.partition { compareFeedKeys(keyOf(it), boundary) <= 0 }
    val keepSet = keep.toHashSet()
    return emit to state.copy(
        bufferA = state.bufferA.filter { it in keepSet },
        bufferB = state.bufferB.filter { it in keepSet },
    )
}

/**
 * What the «الكل» filter displays: an experience card already carries the user's stars, so a separate rating line of the same user
 * (same document id) is dropped. Run on the whole accumulated list, so a card that arrives on a later page also removes a line shown
 * earlier. The «تقييمات» filter shows every line and does not use this.
 */
fun List<PlaceFeedItem>.withoutLinesCoveredByCards(): List<PlaceFeedItem> {
    val cards = filterIsInstance<PlaceFeedItem.ExperienceItem>().mapTo(HashSet()) { it.id }
    return filter { !(it is PlaceFeedItem.RatingItem && it.id in cards) }
}
