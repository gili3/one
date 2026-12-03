package app.jarrabt.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

private const val MAINTENANCE_DOC = "maintenance"

/**
 * Platform settings in `app_settings`. Any signed-in user may read (rules); only staff with `settings.write` may write,
 * stamping `lastModifiedBy` (rules) and leaving a trail in the audit log (`auditSettings` trigger).
 */
class AppSettingsRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    private fun doc() = db.collection("app_settings").document(MAINTENANCE_DOC)

    suspend fun maintenance(): MaintenanceState =
        MaintenanceState(enabled = doc().get().await().getBoolean("enabled") == true)

    suspend fun setMaintenance(enabled: Boolean, staffUid: String) {
        doc().set(mapOf("enabled" to enabled, "lastModifiedBy" to staffUid, "updatedAt" to FieldValue.serverTimestamp())).await()
    }
}
