package app.jarrabt.admin

import app.jarrabt.data.QUEUE_PAGE_SIZE
import app.jarrabt.data.ReportFilter
import app.jarrabt.data.experiencesOldestFirst
import app.jarrabt.data.isLastPage
import app.jarrabt.data.reportStatuses
import app.jarrabt.data.reportsOldestFirst
import app.jarrabt.auth.FUNCTIONS_REGION
import app.jarrabt.data.Experience
import app.jarrabt.data.toExperience
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

/** What [ReportsViewModel] needs from the data layer; the seam that lets tests use a fake instead of Firebase (D14). */
interface ReportsSource {
    suspend fun reports(filter: ReportFilter = ReportFilter.OPEN, after: DocumentSnapshot? = null, pageSize: Long = QUEUE_PAGE_SIZE): ReportPage
    suspend fun target(type: String, id: String): ReportTarget?
    suspend fun resolve(reportId: String, status: String, note: String)
    /** T08: gives a report in review back to the queue (status `new`, nobody holds it). */
    suspend fun release(reportId: String)
    suspend fun hideTarget(type: String, id: String, reason: String, target: ReportTarget?)
    suspend fun setBanned(uid: String, banned: Boolean, reason: String, hideContent: Boolean = false)
}

/** What [ModerationViewModel] needs from the data layer (the experience review queue); the test seam of D14. */
interface ModerationSource {
    suspend fun byStatus(status: String, after: DocumentSnapshot? = null, pageSize: Long = QUEUE_PAGE_SIZE): ExperiencePage
    suspend fun decide(experienceId: String, decision: String, reason: String, updatedAtSeconds: Long, updatedAtNanos: Int)
}

/** Experience review queue. Status changes go through the `moderateExperience` callable (permission + audit log on the server). */
class ModerationRepository(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) : ReportsSource, ModerationSource {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    /**
     * One page of experiences in one status (pending | approved | rejected | hidden). The waiting queue (pending) is oldest first so
     * nothing waits behind a long tail; the other states are history, newest first. Pass the previous page's cursor for the next one.
     * Indexes: status + createdAt in both directions.
     */
    override suspend fun byStatus(status: String, after: DocumentSnapshot?, pageSize: Long): ExperiencePage {
        val direction = if (experiencesOldestFirst(status)) Query.Direction.ASCENDING else Query.Direction.DESCENDING
        var q = db.collection("experiences").whereEqualTo("status", status).orderBy("createdAt", direction).limit(pageSize)
        if (after != null) q = q.startAfter(after)
        val snap = q.get().await()
        return ExperiencePage(snap.documents.mapNotNull { it.toExperience() }, snap.documents.lastOrNull() ?: after, isLastPage(snap.size(), pageSize))
    }

    /**
     * decision: approved | rejected | hidden. A reason is required unless approving.
     * [updatedAtSeconds]/[updatedAtNanos] are the version the moderator saw; the server refuses the decision if the author edited since.
     */
    override suspend fun decide(experienceId: String, decision: String, reason: String, updatedAtSeconds: Long, updatedAtNanos: Int) {
        functions.getHttpsCallable("moderateExperience")
            .call(
                mapOf(
                    "experienceId" to experienceId, "decision" to decision, "reason" to reason,
                    "expectedUpdatedAt" to mapOf("seconds" to updatedAtSeconds, "nanos" to updatedAtNanos),
                ),
            )
            .await()
    }

    // ---------------- reports ----------------

    /**
     * One page of reports. Open reports (new + in review) are oldest first; processed ones and «الكل» are newest first
     * (index: status + createdAt in both directions; «الكل» only orders by createdAt, an automatic single-field index).
     */
    override suspend fun reports(filter: ReportFilter, after: DocumentSnapshot?, pageSize: Long): ReportPage {
        val statuses = reportStatuses(filter)
        val direction = if (reportsOldestFirst(filter)) Query.Direction.ASCENDING else Query.Direction.DESCENDING
        val base = db.collection("reports").let { if (statuses != null) it.whereIn("status", statuses) else it }
        var q = base.orderBy("createdAt", direction).limit(pageSize)
        if (after != null) q = q.startAfter(after)
        val snap = q.get().await()
        val reports = snap.documents.map { d ->
            Report(
                id = d.id, targetType = d.getString("targetType").orEmpty(), targetId = d.getString("targetId").orEmpty(),
                reason = d.getString("reason").orEmpty(), details = d.getString("details").orEmpty(),
                status = d.getString("status").orEmpty(), createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                note = d.getString("note").orEmpty(), handledBy = d.getString("handledBy").orEmpty(),
            )
        }
        return ReportPage(reports, snap.documents.lastOrNull() ?: after, isLastPage(snap.size(), pageSize))
    }

    /** Best-effort preview of what was reported; null when the role cannot read it or it no longer exists. */
    override suspend fun target(type: String, id: String): ReportTarget? = runCatching {
        when (type) {
            "experience" -> db.collection("experiences").document(id).get().await().takeIf { it.exists() }?.let {
                ReportTarget(
                    it.getString("text").orEmpty().ifBlank { it.getString("placeName").orEmpty() }, it.getString("userId"), it.getString("userName"),
                    updatedAtSeconds = it.getTimestamp("updatedAt")?.seconds ?: 0L, updatedAtNanos = it.getTimestamp("updatedAt")?.nanoseconds ?: 0,
                )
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
    override suspend fun resolve(reportId: String, status: String, note: String) {
        functions.getHttpsCallable("resolveReport")
            .call(mapOf("reportId" to reportId, "status" to status, "note" to note)).await()
    }

    /** Only the holder or a Super Admin may release; the server clears `handledBy` and writes the audit entry. */
    override suspend fun release(reportId: String) {
        functions.getHttpsCallable("releaseReport").call(mapOf("reportId" to reportId)).await()
    }

    /** Hides the reported content: experiences through the callable, comments directly (allowed by the rules for moderators). */
    override suspend fun hideTarget(type: String, id: String, reason: String, target: ReportTarget?) {
        when (type) {
            // The version comes from the preview the moderator saw when the report was loaded.
            "experience" -> {
                val seen = target ?: throw IllegalStateException("experience was not previewed")
                decide(id, "hidden", reason, seen.updatedAtSeconds, seen.updatedAtNanos)
            }
            "comment" -> db.collection("comments").document(id).update("status", "hidden").await()
            else -> throw IllegalArgumentException("not hideable")
        }
    }

    /** [hideContent] (ban only): also hides the user's experiences and comments; unbanning never restores them automatically. */
    override suspend fun setBanned(uid: String, banned: Boolean, reason: String, hideContent: Boolean) =
        callBanUser(functions, uid, banned, reason, hideContent)
}

/** The one place that calls `banUser` (permission `users.ban`, audit entry and session revocation are on the server); reports and the users tab both use it. */
internal suspend fun callBanUser(functions: FirebaseFunctions, uid: String, banned: Boolean, reason: String, hideContent: Boolean) {
    functions.getHttpsCallable("banUser")
        .call(mapOf("uid" to uid, "banned" to banned, "reason" to reason, "hideContent" to hideContent)).await()
}

data class ExperiencePage(val items: List<Experience>, val cursor: DocumentSnapshot?, val endReached: Boolean)

data class ReportPage(val reports: List<Report>, val cursor: DocumentSnapshot?, val endReached: Boolean)

data class Report(
    val id: String, val targetType: String, val targetId: String, val reason: String,
    val details: String, val status: String, val createdAtMillis: Long, val note: String = "",
    /** Moderator who took the report (set when it enters review, and kept when it is closed). */
    val handledBy: String = "",
)

data class ReportTarget(
    val preview: String, val authorId: String?, val authorName: String?,
    /** Version of the reported experience when it was previewed (0 for other types). */
    val updatedAtSeconds: Long = 0L, val updatedAtNanos: Int = 0,
)
