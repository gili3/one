package app.jarrabt.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/** Allowed by the rules for user-submitted reports. */
val REPORT_REASONS = listOf("abusive", "spam", "misleading_rating", "bad_image", "incorrect_place", "wrong_info")

/** Reasons offered when reporting an event (all allowed by the rules). */
val EVENT_REPORT_REASONS = listOf("fake_event", "wrong_info", "spam", "abusive")

/** Reports and user blocking (Google Play UGC requirements). Blocks live in `users/{uid}/blocked/{otherUid}`. */
class SafetyRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    suspend fun report(uid: String, targetType: String, targetId: String, reason: String, details: String) {
        val data = hashMapOf<String, Any>(
            "reporterId" to uid, "targetType" to targetType, "targetId" to targetId,
            "reason" to reason, "status" to "new", "createdAt" to FieldValue.serverTimestamp(),
        )
        if (details.isNotBlank()) data["details"] = details.trim().take(500)
        // T11: the report and the user's report counter are written in one batch (rate limit enforced by the rules).
        db.createLimited(uid, REPORT_LIMIT, db.collection("reports").document(), data)
    }

    suspend fun blockedIds(uid: String): Set<String> =
        db.collection("users").document(uid).collection("blocked").get().await().documents.map { it.id }.toSet()

    suspend fun block(uid: String, other: String) {
        db.collection("users").document(uid).collection("blocked").document(other)
            .set(mapOf("userId" to other, "createdAt" to FieldValue.serverTimestamp())).await()
    }

    suspend fun unblock(uid: String, other: String) {
        db.collection("users").document(uid).collection("blocked").document(other).delete().await()
    }

    suspend fun displayName(uid: String): String? =
        db.collection("users").document(uid).get().await().getString("displayName")
}
