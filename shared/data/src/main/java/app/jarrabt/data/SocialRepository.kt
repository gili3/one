package app.jarrabt.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

const val MAX_COMMENT_TEXT = 500
const val COMMENTS_PAGE = 50L

/** One page of comments, oldest first inside the page; [cursor] continues towards older ones until [endReached]. */
data class CommentPage(val items: List<Comment>, val cursor: DocumentSnapshot?, val endReached: Boolean)

data class Comment(
    val id: String,
    val experienceId: String,
    val userId: String,
    val userName: String,
    val text: String,
    val createdAtMillis: Long,
    /** Id of the top-level comment this one answers; empty for a top-level comment (rules allow the `parentId` field). */
    val parentId: String = "",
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
        parentId = getString("parentId").orEmpty(),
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

    /** Batch 6: «مفيد» (id = `{experienceId}_{uid}`), same shape as a like; it shares the like counter of the rate limit. */
    suspend fun isHelpful(experienceId: String, uid: String): Boolean =
        db.collection("helpful").document("${experienceId}_$uid").get().await().exists()

    suspend fun setHelpful(experienceId: String, uid: String, helpful: Boolean) {
        val ref = db.collection("helpful").document("${experienceId}_$uid")
        if (helpful) db.createLimited(uid, LIKE_LIMIT, ref, mapOf("experienceId" to experienceId, "userId" to uid, "createdAt" to FieldValue.serverTimestamp()))
        else ref.delete().await()
    }

    /**
     * The newest [limit] visible comments (or the next older page after [cursor]), oldest first inside the page (index: experienceId +
     * status + createdAt; the same ascending index serves the descending read). Taking the newest keeps a user's own new comment
     * visible however many there are (U-07).
     */
    suspend fun commentsPage(experienceId: String, cursor: DocumentSnapshot? = null, limit: Long = COMMENTS_PAGE): CommentPage {
        var q = db.collection("comments")
            .whereEqualTo("experienceId", experienceId)
            .whereEqualTo("status", "visible")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
        if (cursor != null) q = q.startAfter(cursor)
        val snap = q.get().await()
        return CommentPage(snap.documents.mapNotNull { it.toComment() }.reversed(), snap.documents.lastOrNull(), snap.size() < limit)
    }

    /** [parentId] is the top-level comment being answered (see [replyParentId]); null for a new top-level comment. */
    suspend fun addComment(experienceId: String, uid: String, text: String, parentId: String? = null) {
        // userName must equal users/{uid}.displayName (rules).
        val userName = db.collection("users").document(uid).get().await().getString("displayName")
            ?: throw IllegalStateException("no profile")
        val data = hashMapOf<String, Any>(
            "experienceId" to experienceId, "userId" to uid, "userName" to userName,
            "text" to text.trim(), "status" to "visible", "createdAt" to FieldValue.serverTimestamp(),
        )
        if (!parentId.isNullOrBlank()) data["parentId"] = parentId
        // T11: the comment and the user's comment counter are written in one batch (rate limit enforced by the rules).
        db.createLimited(uid, COMMENT_LIMIT, db.collection("comments").document(), data)
    }

    /** Edits the text of your own comment; the rules let the author change nothing else. */
    suspend fun updateCommentText(commentId: String, text: String) {
        db.collection("comments").document(commentId).update("text", text.trim()).await()
    }

    suspend fun deleteComment(commentId: String) {
        db.collection("comments").document(commentId).delete().await()
    }
}
