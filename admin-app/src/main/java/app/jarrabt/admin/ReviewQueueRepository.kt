package app.jarrabt.admin

import app.jarrabt.auth.FUNCTIONS_REGION
import app.jarrabt.data.QUEUE_PAGE_SIZE
import app.jarrabt.data.isLastPage
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

/** What [ReviewQueueViewModel] needs from the data layer; the seam that lets tests use a fake instead of Firebase. */
interface ReviewQueueSource {
    /** One page of the waiting items, oldest first; [kind] is `comment`, `avatar` or null for both. */
    suspend fun page(kind: String?, after: DocumentSnapshot? = null, pageSize: Long = QUEUE_PAGE_SIZE): ReviewPage

    /** [decision] is `keep` or `remove` (a reason is required for `remove`). The item's version is sent so the server refuses a decision on content that changed. */
    suspend fun decide(item: ReviewItem, decision: String, reason: String)
}

/**
 * T26: comments and profile pictures waiting for a look (post-publication review: the content stays visible meanwhile).
 * The list is read straight from `review_queue` (staff with `comments.moderate`, firestore.rules); decisions go through the
 * `reviewQueueItem` callable (permission, audit log and the content change on the server). Index: kind + queuedAt.
 */
class ReviewQueueRepository(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) : ReviewQueueSource {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    override suspend fun page(kind: String?, after: DocumentSnapshot?, pageSize: Long): ReviewPage {
        var q: Query = db.collection("review_queue")
        if (kind != null) q = q.whereEqualTo("kind", kind)
        q = q.orderBy("queuedAt", Query.Direction.ASCENDING).limit(pageSize)
        if (after != null) q = q.startAfter(after)
        val snap = q.get().await()
        return ReviewPage(snap.documents.mapNotNull { it.toReviewItem() }, snap.documents.lastOrNull() ?: after, isLastPage(snap.size(), pageSize))
    }

    override suspend fun decide(item: ReviewItem, decision: String, reason: String) {
        functions.getHttpsCallable("reviewQueueItem")
            .call(
                mapOf(
                    "itemId" to item.id, "decision" to decision, "reason" to reason,
                    "expectedQueuedAt" to mapOf("seconds" to item.queuedAtSeconds, "nanos" to item.queuedAtNanos),
                ),
            )
            .await()
    }
}

/** An item that is not a comment or an avatar, or has no `queuedAt` (no version to decide on), is not shown. */
private fun DocumentSnapshot.toReviewItem(): ReviewItem? {
    val kind = getString("kind")?.takeIf { it == REVIEW_KIND_COMMENT || it == REVIEW_KIND_AVATAR } ?: return null
    val queuedAt = getTimestamp("queuedAt") ?: return null
    return ReviewItem(
        id = id, kind = kind, userId = getString("userId").orEmpty(), userName = getString("userName").orEmpty(),
        text = getString("text").orEmpty(), photoUrl = getString("photoUrl").orEmpty(),
        queuedAtMillis = queuedAt.toDate().time, queuedAtSeconds = queuedAt.seconds, queuedAtNanos = queuedAt.nanoseconds,
    )
}

const val REVIEW_KIND_COMMENT = "comment"
const val REVIEW_KIND_AVATAR = "avatar"

data class ReviewItem(
    /** `comment_<commentId>` or `avatar_<uid>`. */
    val id: String,
    val kind: String,
    /** The author of the comment, or the owner of the picture. */
    val userId: String,
    val userName: String,
    /** The comment text (comments only). */
    val text: String = "",
    /** The picture URL (avatars only). */
    val photoUrl: String = "",
    val queuedAtMillis: Long = 0L,
    /** The version the moderator saw; sent back with the decision. */
    val queuedAtSeconds: Long = 0L,
    val queuedAtNanos: Int = 0,
)

data class ReviewPage(val items: List<ReviewItem>, val cursor: DocumentSnapshot?, val endReached: Boolean)
