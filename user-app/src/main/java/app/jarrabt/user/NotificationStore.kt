package app.jarrabt.user

import android.content.Context
import app.jarrabt.data.NotificationPrefs

/**
 * T25: a local copy of the signed-in account's notification switches and of the FCM topics this device joined, so the messaging
 * service (which may run with the app closed) never needs the network to honour a switch. Holds no personal data beyond the account id
 * the switches belong to, and is cleared when the device is released at sign-out.
 */
class NotificationStore(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("notifications", Context.MODE_PRIVATE)

    /** The saved switches of [uid]; everything on when none are stored for this account. */
    fun prefs(uid: String): NotificationPrefs =
        if (sp.getString(KEY_UID, null) != uid) NotificationPrefs()
        else NotificationPrefs(sp.getBoolean(KEY_EXPERIENCES, true), sp.getBoolean(KEY_COMMENTS, true), sp.getBoolean(KEY_EVENTS, true))

    fun savePrefs(uid: String, prefs: NotificationPrefs) {
        sp.edit().putString(KEY_UID, uid)
            .putBoolean(KEY_EXPERIENCES, prefs.experiences).putBoolean(KEY_COMMENTS, prefs.comments).putBoolean(KEY_EVENTS, prefs.events).apply()
    }

    fun joinedTopics(): Set<String> = sp.getStringSet(KEY_TOPICS, null)?.toSet().orEmpty()

    fun setJoinedTopics(topics: Set<String>) { sp.edit().putStringSet(KEY_TOPICS, topics.toSet()).apply() }

    fun clear() { sp.edit().clear().apply() }

    private companion object {
        const val KEY_UID = "uid"
        const val KEY_EXPERIENCES = "experiences"
        const val KEY_COMMENTS = "comments"
        const val KEY_EVENTS = "events"
        const val KEY_TOPICS = "topics"
    }
}
