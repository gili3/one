package app.jarrabt.data

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * T11: creates [target] and moves the user's counter `users/{uid}/limits/{kind}` in ONE batch, which is what the rules demand
 * (`limitBumped`). The counter's `lastId` is the new document's id, so a batch cannot carry a second document under the same bump.
 * Throws [RateLimitedException] without writing anything when the maximum of the window is reached.
 */
internal suspend fun FirebaseFirestore.createLimited(
    uid: String, spec: LimitSpec, target: DocumentReference, data: Map<String, Any>, nowMillis: Long = System.currentTimeMillis(),
) {
    val limitRef = collection("users").document(uid).collection("limits").document(spec.kind)
    val prev = limitRef.get().await().takeIf { it.exists() }
    val prevStart = prev?.getTimestamp("start")
    val step = nextLimitStep(spec, prevStart?.toDate()?.time, prev?.getLong("count") ?: 0L, nowMillis)
    val counter: Map<String, Any> = when (step) {
        LimitStep.Blocked -> throw RateLimitedException(spec.kind)
        LimitStep.Fresh -> mapOf("start" to FieldValue.serverTimestamp(), "count" to 1L)
        is LimitStep.Next -> mapOf("start" to (prevStart as Timestamp), "count" to step.count)
    }
    batch()
        .set(limitRef, counter + mapOf("at" to FieldValue.serverTimestamp(), "lastId" to target.id))
        .set(target, data)
        .commit().await()
}
