package app.jarrabt.data

import com.google.firebase.firestore.AggregateSource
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
}
