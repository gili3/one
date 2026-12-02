package app.jarrabt.admin

import app.jarrabt.auth.FUNCTIONS_REGION
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

data class StaffMember(val uid: String, val name: String, val role: String, val perms: List<String>)

data class FoundUser(val uid: String, val email: String, val name: String, val isStaff: Boolean, val isSuper: Boolean)

data class AuditEntry(
    val id: String, val actorId: String, val action: String, val collection: String,
    val docId: String, val note: String, val createdAtMillis: Long,
)

/** Roles are changed only through callables (claims + `admin_users` + audit entry on the server); the log is read-only. */
class StaffRepository(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    /** Readable only with `admins.manage` (Super Admin) per the rules. */
    suspend fun staff(): List<StaffMember> {
        val docs = db.collection("admin_users").get().await().documents
        return docs.map { d ->
            val name = runCatching { db.collection("users").document(d.id).get().await().getString("displayName") }.getOrNull().orEmpty()
            StaffMember(
                uid = d.id, name = name, role = d.getString("role").orEmpty(),
                perms = (d.get("perms") as? List<*>)?.filterIsInstance<String>().orEmpty(),
            )
        }.sortedBy { it.name }
    }

    suspend fun findByEmail(email: String): FoundUser {
        val data = functions.getHttpsCallable("lookupUserByEmail").call(mapOf("email" to email.trim())).await().getData() as Map<*, *>
        return FoundUser(
            uid = data["uid"] as String, email = data["email"] as? String ?: email,
            name = data["displayName"] as? String ?: "",
            isStaff = data["admin"] == true, isSuper = data["superAdmin"] == true,
        )
    }

    suspend fun setRole(uid: String, role: String) {
        functions.getHttpsCallable("setAdminRole").call(mapOf("uid" to uid, "role" to role)).await()
    }

    suspend fun removeRole(uid: String) {
        functions.getHttpsCallable("removeAdminRole").call(mapOf("uid" to uid)).await()
    }

    /** Newest first (single-field index on createdAt); needs `audit.read`. */
    suspend fun audit(limit: Long = 100): List<AuditEntry> =
        db.collection("audit_logs").orderBy("createdAt", Query.Direction.DESCENDING).limit(limit)
            .get().await().documents.map { d ->
                AuditEntry(
                    id = d.id, actorId = d.getString("actorId").orEmpty(), action = d.getString("action").orEmpty(),
                    collection = d.getString("collection").orEmpty(), docId = d.getString("docId").orEmpty(),
                    note = d.getString("note").orEmpty(), createdAtMillis = d.getTimestamp("createdAt")?.toDate()?.time ?: 0L,
                )
            }
}

/** Presets accepted by the `setAdminRole` callable (`ROLE_PRESETS` in common.ts). */
val ASSIGNABLE_ROLES = listOf("admin", "moderator", "place_manager", "event_manager")
