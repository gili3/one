package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

const val MAX_COMMENT_TEXT = 500

data class Comment(
    val id: String,
    val experienceId: String,
    val userId: String,
    val userName: String,
    val text: String,
    val createdAtMillis: Long,
)

fun DocumentSnapshot.toComment(): Comment? {
    val text = getString("text") ?: return null
    return Comment(
        id = id,
        experienceId = getString("experienceId").orEmpty(),
        userId = getString("userId").orEmpty(),
        userName = getString("userName").orEmpty(),
        text = text,
        createdAtMillis = getTimestamp("createdAt")?.toDate()?.time ?: 0L,
    )
}

/** Likes (id = `{experienceId}_{uid}`) and comments. Counters are maintained by Cloud Functions, never by the client. */
class SocialRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    suspend fun isLiked(experienceId: String, uid: String): Boolean =
        db.collection("likes").document("${experienceId}_$uid").get().await().exists()

    suspend fun setLiked(experienceId: String, uid: String, liked: Boolean) {
        val ref = db.collection("likes").document("${experienceId}_$uid")
        // T11: creating a like moves the user's like counter in the same batch; removing one is not limited.
        if (liked) db.createLimited(uid, LIKE_LIMIT, ref, mapOf("experienceId" to experienceId, "userId" to uid, "createdAt" to FieldValue.serverTimestamp()))
        else ref.delete().await()
    }

    /**
     * The newest [limit] visible comments, shown oldest first (index: experienceId + status + createdAt; the same ascending
     * index serves the descending read). Taking the newest keeps a user's own new comment visible once there are more than [limit] (U-07).
     */
    suspend fun comments(experienceId: String, limit: Long = 100): List<Comment> =
        db.collection("comments")
            .whereEqualTo("experienceId", experienceId)
            .whereEqualTo("status", "visible")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
            .get().await().documents.mapNotNull { it.toComment() }.reversed()

    suspend fun addComment(experienceId: String, uid: String, text: String) {
        // userName must equal users/{uid}.displayName (rules).
        val userName = db.collection("users").document(uid).get().await().getString("displayName")
            ?: throw IllegalStateException("no profile")
        // T11: the comment and the user's comment counter are written in one batch (rate limit enforced by the rules).
        db.createLimited(
            uid, COMMENT_LIMIT, db.collection("comments").document(),
            hashMapOf(
                "experienceId" to experienceId, "userId" to uid, "userName" to userName,
                "text" to text.trim(), "status" to "visible", "createdAt" to FieldValue.serverTimestamp(),
            ),
        )
    }

    suspend fun deleteComment(commentId: String) {
        db.collection("comments").document(commentId).delete().await()
    }
}
