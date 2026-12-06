package app.jarrabt.admin

import app.jarrabt.data.DashboardCard
import com.google.firebase.Timestamp
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import java.util.Date

/** What [DashboardViewModel] needs from the data layer; the seam that lets tests use a fake instead of Firebase (D14). */
interface DashboardSource {
    suspend fun count(card: DashboardCard, nowMillis: Long): Int
    suspend fun recentActivity(limit: Long = 6): List<AuditEntry>
}

/** Admin home counters (server-side `count()`, no documents are read) and the latest audit entries. */
class DashboardRepository(
    private val db: FirebaseFirestore,
    private val staff: StaffRepository,
) : DashboardSource {
    constructor() : this(FirebaseFirestore.getInstance(), StaffRepository())

    private suspend fun Query.total(): Int = count().get(AggregateSource.SERVER).await().count.toInt()

    /**
     * PENDING: experiences waiting for review. REPORTS: new + in-review reports. USERS: profile documents.
     * EVENTS: published events that have not started yet (same rule as the user home page).
     * Queries carry the constraints the Firestore rules require; EVENTS needs the (status, startsAt) index.
     */
    override suspend fun count(card: DashboardCard, nowMillis: Long): Int = when (card) {
        DashboardCard.PENDING -> db.collection("experiences").whereEqualTo("status", "pending").total()
        DashboardCard.REPORTS -> db.collection("reports").whereIn("status", listOf("new", "in_review")).total()
        DashboardCard.USERS -> db.collection("users").total()
        DashboardCard.EVENTS -> db.collection("events").whereEqualTo("status", "published")
            .whereGreaterThanOrEqualTo("startsAt", Timestamp(Date(nowMillis))).total()
    }

    /** Needs `audit.read`. */
    override suspend fun recentActivity(limit: Long): List<AuditEntry> = staff.audit(limit)
}
