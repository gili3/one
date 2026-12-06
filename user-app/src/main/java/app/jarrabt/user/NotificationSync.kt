package app.jarrabt.user

import android.content.Context
import app.jarrabt.data.NotificationPrefs
import app.jarrabt.data.NotificationsRepository
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.topicChanges
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await

/** What the notification settings screen needs; a fake stands in for it in tests. */
interface NoticeSettingsSource {
    suspend fun load(uid: String): NotificationPrefs
    suspend fun save(uid: String, prefs: NotificationPrefs)
    /** Joins the events topic of every city while the events switch is on, leaves them all when it is off. */
    suspend fun applyTopics(prefs: NotificationPrefs)
    /** Called before signing out: this device stops receiving the account's notices. */
    suspend fun release(uid: String)
}

/**
 * T25: keeps this device registered for the signed-in account and mirrors the user's switches locally, so the messaging service can
 * decide without the network. Every failure here is non-fatal: the next app start repeats the sync.
 */
class NotificationSync(
    private val store: NotificationStore,
    private val repo: NotificationsRepository = NotificationsRepository(),
    private val places: PlacesRepository = PlacesRepository(),
) : NoticeSettingsSource {
    constructor(context: Context) : this(NotificationStore(context))

    override suspend fun load(uid: String): NotificationPrefs = repo.prefs(uid).also { store.savePrefs(uid, it) }

    override suspend fun save(uid: String, prefs: NotificationPrefs) {
        repo.savePrefs(uid, prefs)
        store.savePrefs(uid, prefs)
    }

    override suspend fun applyTopics(prefs: NotificationPrefs) {
        val joined = store.joinedTopics()
        // Without the switch on, no city list is needed: just leave what was joined. With it on and no city list, keep things as they are.
        val cities = if (prefs.events) (runCatching { places.cities().map { it.id } }.getOrNull() ?: return) else emptyList()
        val changes = topicChanges(cities, prefs.events, joined)
        val messaging = FirebaseMessaging.getInstance()
        changes.unsubscribe.forEach { topic ->
            runCatching { messaging.unsubscribeFromTopic(topic).await() }.onSuccess { store.setJoinedTopics(store.joinedTopics() - topic) }
        }
        changes.subscribe.forEach { topic ->
            runCatching { messaging.subscribeToTopic(topic).await() }.onSuccess { store.setJoinedTopics(store.joinedTopics() + topic) }
        }
    }

    /** App start (and new FCM token): refresh the saved switches, register this device's token, follow the right topics. */
    suspend fun sync(uid: String) {
        val prefs = runCatching { load(uid) }.getOrNull() ?: store.prefs(uid)
        runCatching { repo.registerDevice(uid, FirebaseMessaging.getInstance().token.await()) }
        runCatching { applyTopics(prefs) }
    }

    /** Registers [token] (from `onNewToken`) for [uid]; the next [sync] does it again if this fails. */
    suspend fun registerToken(uid: String, token: String) {
        runCatching { repo.registerDevice(uid, token) }
    }

    override suspend fun release(uid: String) {
        val messaging = FirebaseMessaging.getInstance()
        runCatching { repo.removeDevice(uid, messaging.token.await()) }
        runCatching { messaging.deleteToken().await() } // the old token (and its topics) is dead; a new one is made at the next sign-in
        store.clear()
    }
}
