package app.jarrabt.data

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

/**
 * T25: this device's FCM token and the user's notification switches.
 * `users/{uid}/devices/{sha256(token)}` = {token, updatedAt}; `users/{uid}/prefs/notifications` = {experiences, comments, events, updatedAt}.
 * Both are readable and writable by their owner only (verified, non-blocked); the server functions read them with the Admin SDK.
 */
class NotificationsRepository(private val db: FirebaseFirestore) {
    constructor() : this(FirebaseFirestore.getInstance())

    private fun device(uid: String, token: String) = db.collection("users").document(uid).collection("devices").document(deviceDocId(token))
    private fun prefsDoc(uid: String) = db.collection("users").document(uid).collection("prefs").document("notifications")

    /** Writes (or refreshes) this device's token. A token the rules would refuse is skipped. */
    suspend fun registerDevice(uid: String, token: String) {
        if (!isRegistrableToken(token)) return
        device(uid, token).set(mapOf("token" to token, "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    suspend fun removeDevice(uid: String, token: String) {
        if (!isRegistrableToken(token)) return
        device(uid, token).delete().await()
    }

    /** The saved switches; all on when the user never changed them. */
    suspend fun prefs(uid: String): NotificationPrefs = NotificationPrefs.fromFields(prefsDoc(uid).get().await().data)

    suspend fun savePrefs(uid: String, prefs: NotificationPrefs) {
        val fields = hashMapOf<String, Any>().apply { putAll(prefs.toFields()); put("updatedAt", FieldValue.serverTimestamp()) }
        prefsDoc(uid).set(fields).await()
    }
}
