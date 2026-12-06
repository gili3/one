package app.jarrabt.admin

import app.jarrabt.auth.FUNCTIONS_REGION
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.functions.FirebaseFunctions
import kotlinx.coroutines.tasks.await

data class StaffMember(val uid: String, val name: String, val role: String, val perms: List<String>)

/** Result of the T12 audit: who cannot sign in with Google (uids), and whether `STAFF_GOOGLE_ONLY` is already on. */
data class SignInAudit(val enabled: Boolean, val safeToEnable: Boolean, val withoutGoogle: List<String>)

data class FoundUser(val uid: String, val email: String, val name: String, val isStaff: Boolean, val isSuper: Boolean)

data class AuditEntry(
    val id: String, val actorId: String, val action: String, val collection: String,
    val docId: String, val note: String, val createdAtMillis: Long,
)

/** What [AuditViewModel] needs from the data layer (D14). */
interface AuditSource {
    suspend fun audit(limit: Long = 100): List<AuditEntry>
}

/** What [StaffViewModel] needs from the data layer; the seam that lets tests use a fake instead of Firebase (D14). */
interface StaffSource {
    suspend fun staff(): List<StaffMember>
    suspend fun findByEmail(email: String): FoundUser
    suspend fun setRole(uid: String, role: String, perms: List<String>? = null)
    suspend fun removeRole(uid: String)
    suspend fun signInAudit(): SignInAudit
}

/** Roles are changed only through callables (claims + `admin_users` + audit entry on the server); the log is read-only. */
class StaffRepository(
    private val db: FirebaseFirestore,
    private val functions: FirebaseFunctions,
) : StaffSource, AuditSource {
    constructor() : this(FirebaseFirestore.getInstance(), FirebaseFunctions.getInstance(FUNCTIONS_REGION))

    /** Readable only with `admins.manage` (Super Admin) per the rules. */
    override suspend fun staff(): List<StaffMember> {
        val docs = db.collection("admin_users").get().await().documents
        return docs.map { d ->
            val name = runCatching { db.collection("users").document(d.id).get().await().getString("displayName") }.getOrNull().orEmpty()
            StaffMember(
                uid = d.id, name = name, role = d.getString("role").orEmpty(),
                perms = (d.get("perms") as? List<*>)?.filterIsInstance<String>().orEmpty(),
            )
        }.sortedBy { it.name }
    }

    override suspend fun findByEmail(email: String): FoundUser {
        val data = functions.getHttpsCallable("lookupUserByEmail").call(mapOf("email" to email.trim())).await().getData() as Map<*, *>
        return FoundUser(
            uid = data["uid"] as String, email = data["email"] as? String ?: email,
            name = data["displayName"] as? String ?: "",
            isStaff = data["admin"] == true, isSuper = data["superAdmin"] == true,
        )
    }

    /** [perms] null = the role's preset; otherwise exactly this list (per-account permissions, never `admins.manage`). */
    override suspend fun setRole(uid: String, role: String, perms: List<String>?) {
        val data = buildMap<String, Any> {
            put("uid", uid)
            put("role", role)
            if (perms != null) put("perms", perms)
        }
        functions.getHttpsCallable("setAdminRole").call(data).await()
    }

    override suspend fun removeRole(uid: String) {
        functions.getHttpsCallable("removeAdminRole").call(mapOf("uid" to uid)).await()
    }

    override suspend fun signInAudit(): SignInAudit {
        val data = functions.getHttpsCallable("auditStaffSignIn").call().await().getData() as Map<*, *>
        return SignInAudit(
            enabled = data["enabled"] == true, safeToEnable = data["safeToEnable"] == true,
            withoutGoogle = (data["withoutGoogle"] as? List<*>)?.filterIsInstance<String>().orEmpty(),
        )
    }

    /** Newest first (single-field index on createdAt); needs `audit.read`. */
    override suspend fun audit(limit: Long): List<AuditEntry> =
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

/** What each preset grants (`ROLE_PRESETS` in common.ts; `permissions.sync.test.mjs` fails when they drift). Shown in the grant confirmation. */
val ROLE_PRESETS: Map<String, List<String>> = mapOf(
    "admin" to listOf("places.write", "taxonomy.write", "experiences.moderate", "comments.moderate", "reports.manage", "users.ban", "audit.read", "events.write"),
    "moderator" to listOf("experiences.moderate", "comments.moderate", "reports.manage"),
    "place_manager" to listOf("places.write", "taxonomy.write"),
    "event_manager" to listOf("events.write"),
)

/** Permissions a Super Admin can give one account on top of / instead of a preset (`ALL_PERMS` in common.ts minus `admins.manage`, which stays Super Admin only). */
val ASSIGNABLE_PERMS = listOf(
    "places.write", "places.delete", "taxonomy.write",
    "experiences.moderate", "comments.moderate", "reports.manage",
    "users.ban", "settings.write", "audit.read", "events.write",
)
