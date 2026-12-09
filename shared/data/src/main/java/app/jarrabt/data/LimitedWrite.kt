package app.jarrabt.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.tasks.await

/**
 * T11: creates [target] and moves the user's counter `users/{uid}/limits/{kind}` in ONE batch, which is what the rules demand
 * (`limitBumped`). The counter's `lastId` is the new document's id, so a batch cannot carry a second document under the same bump.
 * Throws [RateLimitedException] without writing anything when the maximum of the window is reached.
 */
internal suspend fun FirebaseFirestore.createLimited(
    uid: String, spec: LimitSpec, target: DocumentReference, data: Map<String, Any>, nowMillis: Long = System.currentTimeMillis(),
) {
    val batch = batch()
    batch.set(limitCounterRef(uid, spec), nextLimitCounter(uid, spec, target.id, nowMillis))
    batch.set(target, data)
    batch.commit().await()
}

private fun FirebaseFirestore.limitCounterRef(uid: String, spec: LimitSpec) =
    collection("users").document(uid).collection("limits").document(spec.kind)

/** Reads the user's counter and returns what the next bump must write (including `at` and `lastId`). Throws [RateLimitedException] at the maximum. */
private suspend fun FirebaseFirestore.nextLimitCounter(uid: String, spec: LimitSpec, lastId: String, nowMillis: Long): Map<String, Any> {
    val prev = limitCounterRef(uid, spec).get().await().takeIf { it.exists() }
    val prevStart = prev?.getTimestamp("start")
    val counter: Map<String, Any> = when (val step = nextLimitStep(spec, prevStart?.toDate()?.time, prev?.getLong("count") ?: 0L, nowMillis)) {
        LimitStep.Blocked -> throw RateLimitedException(spec.kind)
        LimitStep.Fresh -> mapOf("start" to FieldValue.serverTimestamp(), "count" to 1L)
        is LimitStep.Next -> mapOf("start" to (prevStart as Timestamp), "count" to step.count)
    }
    return counter + mapOf("at" to FieldValue.serverTimestamp(), "lastId" to lastId)
}

/**
 * S3: adds the user's star rating of [placeId] to [batch], together with the bump of the `ratings` counter the rules demand
 * (create AND update). Returns false, adding nothing, when the stored rating already has these [stars]. The caller commits [batch],
 * so a review and its rating can travel in one commit (D2). Throws [RateLimitedException] without staging anything at the maximum.
 */
internal suspend fun FirebaseFirestore.stageRating(
    batch: WriteBatch, uid: String, placeId: String, stars: Int, nowMillis: Long = System.currentTimeMillis(),
): Boolean {
    val ref = collection("ratings").document(ratingDocId(placeId, uid))
    val existing = ref.get().await().takeIf { it.exists() }?.getLong("rating")?.toInt()
    val write = ratingWriteFor(existing, stars)
    if (write == RatingWrite.None) return false
    batch.set(limitCounterRef(uid, RATING_LIMIT), nextLimitCounter(uid, RATING_LIMIT, ref.id, nowMillis))
    if (write == RatingWrite.Create) {
        batch.set(ref, mapOf(
            "userId" to uid, "placeId" to placeId, "rating" to stars,
            "createdAt" to FieldValue.serverTimestamp(), "updatedAt" to FieldValue.serverTimestamp(),
        ))
    } else {
        batch.update(ref, mapOf("rating" to stars, "updatedAt" to FieldValue.serverTimestamp()))
    }
    return true
}
