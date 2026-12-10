package app.jarrabt.data

import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * S3 of RATINGS_SPLIT_PLAN: the user's own star ratings (`ratings/{placeId}_{uid}`). A rating needs no text, photo or review and counts
 * at once; the place averages are computed from this collection by the `onRatingWritten` function. The rules let a user read, change and
 * delete only their own rating, and demand a bump of the `ratings` counter on every create and update (see [stageRating]).
 */
class RatingsRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    private fun ref(placeId: String, uid: String) = db.collection("ratings").document(ratingDocId(placeId, uid))

    /** The signed-in user's stars for a place (1..5), or null when they never rated it. */
    suspend fun mine(placeId: String, uid: String): Int? =
        ref(placeId, uid).get().await().takeIf { it.exists() }?.getLong("rating")?.toInt()?.takeIf { isValidStars(it) }

    /**
     * Saves the user's rating: creates it, or changes the stars of the existing one. Same stars as stored = no write and no limit step.
     * Throws [RateLimitedException] when the user has used the window's maximum, [IllegalArgumentException] for stars outside 1..5.
     */
    suspend fun save(uid: String, placeId: String, stars: Int) {
        val batch = db.batch()
        if (db.stageRating(batch, uid, placeId, stars)) batch.commit().await()
    }

    /** Removes the user's rating (the function recomputes the place). Deleting a missing rating is not an error. */
    suspend fun delete(uid: String, placeId: String) {
        ref(placeId, uid).delete().await()
    }

    /** How many places the user rated: one cheap aggregation read. The `userId` filter is what lets the rules answer the query. */
    suspend fun count(uid: String): Int =
        db.collection("ratings").whereEqualTo("userId", uid).count().get(AggregateSource.SERVER).await().count.toInt()

    /**
     * edit.md §8: the ratings of a place, newest first (index: placeId + createdAt), one page after [cursor]. The rules let a signed-in
     * user list ratings only with a limit of at most 50, which is why every read here carries one.
     */
    suspend fun forPlace(placeId: String, cursor: DocumentSnapshot?): RatingPage {
        var q: Query = db.collection("ratings").whereEqualTo("placeId", placeId).orderBy("createdAt", Query.Direction.DESCENDING)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.limit(PAGE_SIZE).get().await()
        return RatingPage(snap.documents.mapNotNull { it.toRatingEntry() }, snap.documents.lastOrNull(), snap.size() < PAGE_SIZE)
    }

    /** Ratings by document id (`placeId_uid`), for the stars of experience cards (§3.3). Missing ids are simply absent. */
    suspend fun byIds(ids: Collection<String>): Map<String, RatingEntry> =
        ids.distinct().chunked(30).flatMap { chunk -> // whereIn takes at most 30 values
            db.collection("ratings").whereIn(FieldPath.documentId(), chunk).limit(30).get().await().documents.mapNotNull { it.toRatingEntry() }
        }.associateBy { it.id }
}

data class RatingPage(val items: List<RatingEntry>, val cursor: DocumentSnapshot?, val endReached: Boolean)

fun DocumentSnapshot.toRatingEntry(): RatingEntry? {
    val stars = getLong("rating")?.toInt()?.takeIf { isValidStars(it) } ?: return null
    return RatingEntry(
        id = id, userId = getString("userId").orEmpty(), placeId = getString("placeId").orEmpty(), stars = stars,
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
    )
}
