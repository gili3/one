package app.jarrabt.admin

import app.jarrabt.data.ReportFilter
import app.jarrabt.data.reportStatuses
import app.jarrabt.auth.FUNCTIONS_REGION
import app.jarrabt.data.Experience
import app.jarrabt.data.toExperience
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

/** Experience review queue. Status changes go through the `moderateExperience` callable (permission + audit log on the server). */
class ModerationRepository(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    /** Experiences in one status (pending | approved | hidden), newest first (index: status + createdAt). */
    suspend fun byStatus(status: String, limit: Long = 50): List<Experience> =
        db.collection("experiences").whereEqualTo("status", status)
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.mapNotNull { it.toExperience() }

    /** decision: approved | rejected | hidden. A reason is required unless approving. */
    suspend fun decide(experienceId: String, decision: String, reason: String) {
        functions.getHttpsCallable("moderateExperience")
            .call(mapOf("experienceId" to experienceId, "decision" to decision, "reason" to reason))
            .await()
    }

    // ---------------- reports ----------------

    /** Open reports (new + in review), newest first (index: status + createdAt). */
    suspend fun reports(filter: ReportFilter = ReportFilter.OPEN, limit: Long = 50): List<Report> {
        val statuses = reportStatuses(filter)
        // Same composite index (status, createdAt↓) for the status filters; «الكل» only orders by createdAt (automatic single-field index).
        val base = db.collection("reports").let { if (statuses != null) it.whereIn("status", statuses) else it }
        return base.orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.map { d ->
                Report(
                    id = d.id, targetType = d.getString("targetType").orEmpty(), targetId = d.getString("targetId").orEmpty(),
                    reason = d.getString("reason").orEmpty(), details = d.getString("details").orEmpty(),
                    status = d.getString("status").orEmpty(), createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                    note = d.getString("note").orEmpty(),
                )
            }
    }

    /** Best-effort preview of what was reported; null when the role cannot read it or it no longer exists. */
    suspend fun target(type: String, id: String): ReportTarget? = runCatching {
        when (type) {
            "experience" -> db.collection("experiences").document(id).get().await().takeIf { it.exists() }?.let {
                ReportTarget(it.getString("text").orEmpty().ifBlank { it.getString("placeName").orEmpty() }, it.getString("userId"), it.getString("userName"))
            }
            "comment" -> db.collection("comments").document(id).get().await().takeIf { it.exists() }?.let {
                ReportTarget(it.getString("text").orEmpty(), it.getString("userId"), it.getString("userName"))
            }
            "user" -> ReportTarget("", id, db.collection("users").document(id).get().await().getString("displayName"))
            "place" -> db.collection("places").document(id).get().await().takeIf { it.exists() }?.let {
                ReportTarget(it.getString("name").orEmpty(), null, null)
            }
            "event" -> db.collection("events").document(id).get().await().takeIf { it.exists() }?.let {
                ReportTarget(it.getString("title").orEmpty(), null, null)
            }
            else -> null
        }
    }.getOrNull()

    /** status: in_review | resolved | rejected (server writes handledBy and the audit log). */
    suspend fun resolve(reportId: String, status: String, note: String) {
        functions.getHttpsCallable("resolveReport")
            .call(mapOf("reportId" to reportId, "status" to status, "note" to note)).await()
    }

    /** Hides the reported content: experiences through the callable, comments directly (allowed by the rules for moderators). */
    suspend fun hideTarget(type: String, id: String, reason: String) {
        when (type) {
            "experience" -> decide(id, "hidden", reason)
            "comment" -> db.collection("comments").document(id).update("status", "hidden").await()
            else -> throw IllegalArgumentException("not hideable")
        }
    }

    suspend fun setBanned(uid: String, banned: Boolean, reason: String) {
        functions.getHttpsCallable("banUser")
            .call(mapOf("uid" to uid, "banned" to banned, "reason" to reason)).await()
    }
}

data class Report(
    val id: String, val targetType: String, val targetId: String, val reason: String,
    val details: String, val status: String, val createdAtMillis: Long, val note: String = "",
)

data class ReportTarget(val preview: String, val authorId: String?, val authorName: String?)
