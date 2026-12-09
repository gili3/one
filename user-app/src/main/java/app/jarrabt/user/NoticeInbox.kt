package app.jarrabt.user

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One received notification kept for the inbox screen. [kind] is a ShareKind name (PLACE or EVENT), [targetId] the place or event it opens. */
data class InboxItem(
    val id: String, val kind: String, val targetId: String, val title: String, val text: String, val atMillis: Long, val read: Boolean,
)

/**
 * A small on-device list of the pushes this account received (newest first, at most [MAX]), so they can be read again inside the app.
 * Kept per account in private app storage; nothing leaves the device. [changes] ticks on every change so screens can refresh.
 */
object NoticeInbox {
    private const val MAX = 50
    val changes = MutableStateFlow(0)

    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("notice_inbox", Context.MODE_PRIVATE)
    private fun key(uid: String) = "items_$uid"

    @Synchronized
    fun list(ctx: Context, uid: String): List<InboxItem> = runCatching {
        val a = JSONArray(sp(ctx).getString(key(uid), "[]"))
        List(a.length()) {
            val o = a.getJSONObject(it)
            InboxItem(o.getString("id"), o.getString("kind"), o.getString("targetId"), o.getString("title"), o.getString("text"), o.getLong("at"), o.getBoolean("read"))
        }
    }.getOrDefault(emptyList())

    fun unread(ctx: Context, uid: String): Int = list(ctx, uid).count { !it.read }

    @Synchronized
    fun add(ctx: Context, uid: String, item: InboxItem) = save(ctx, uid, (listOf(item) + list(ctx, uid)).take(MAX))

    @Synchronized
    fun markRead(ctx: Context, uid: String, id: String) = save(ctx, uid, list(ctx, uid).map { if (it.id == id) it.copy(read = true) else it })

    @Synchronized
    fun markAllRead(ctx: Context, uid: String) = save(ctx, uid, list(ctx, uid).map { it.copy(read = true) })

    @Synchronized
    fun clear(ctx: Context, uid: String) = save(ctx, uid, emptyList())

    private fun save(ctx: Context, uid: String, items: List<InboxItem>) {
        val a = JSONArray()
        items.forEach {
            a.put(JSONObject().put("id", it.id).put("kind", it.kind).put("targetId", it.targetId).put("title", it.title).put("text", it.text).put("at", it.atMillis).put("read", it.read))
        }
        sp(ctx).edit().putString(key(uid), a.toString()).apply()
        changes.value = changes.value + 1
    }
}
