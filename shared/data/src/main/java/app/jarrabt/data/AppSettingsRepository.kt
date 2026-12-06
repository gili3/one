package app.jarrabt.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

private const val MAINTENANCE_DOC = "maintenance"
private const val VERSIONS_DOC = "versions"

/** What the maintenance switch needs from the data layer; the seam that lets tests use a fake instead of Firebase (D14). */
interface MaintenanceSource {
    suspend fun maintenance(): MaintenanceState
    suspend fun setMaintenance(enabled: Boolean, staffUid: String)
}

/** What the minimum-version setting needs from the data layer (fake in tests). */
interface VersionsSource {
    suspend fun versions(): VersionPolicy
    suspend fun setMinUserVersion(code: Long, staffUid: String)
}

/**
 * Platform settings in `app_settings`. Any signed-in user may read (rules); only staff with `settings.write` may write,
 * stamping `lastModifiedBy` (rules) and leaving a trail in the audit log (`auditSettings` trigger).
 */
class AppSettingsRepository(private val db: FirebaseFirestore) : MaintenanceSource, VersionsSource {
    constructor() : this(FirebaseFirestore.getInstance())

    private fun doc() = db.collection("app_settings").document(MAINTENANCE_DOC)

    override suspend fun maintenance(): MaintenanceState =
        MaintenanceState(enabled = doc().get().await().getBoolean("enabled") == true)

    /** Minimum versionCode the user app may run (field `minUserVersionCode` of `app_settings/versions`; edited from the admin app's «النظام»). */
    override suspend fun versions(): VersionPolicy =
        VersionPolicy(minUserVersionCode = db.collection("app_settings").document(VERSIONS_DOC).get().await().getLong("minUserVersionCode") ?: 0L)

    override suspend fun setMaintenance(enabled: Boolean, staffUid: String) {
        doc().set(mapOf("enabled" to enabled, "lastModifiedBy" to staffUid, "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    override suspend fun setMinUserVersion(code: Long, staffUid: String) {
        db.collection("app_settings").document(VERSIONS_DOC)
            .set(mapOf("minUserVersionCode" to code, "lastModifiedBy" to staffUid, "updatedAt" to FieldValue.serverTimestamp())).await()
    }
}
