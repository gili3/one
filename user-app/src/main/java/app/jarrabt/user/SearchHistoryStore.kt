package app.jarrabt.user

import android.content.Context
import app.jarrabt.data.decodeSearchHistory
import app.jarrabt.data.encodeSearchHistory

/** Batch 5: the recent searches of one account, in a private preferences file on this device only. Another account never reads them. */
class SearchHistoryStore(context: Context, private val uid: String) {
    private val prefs = context.applicationContext.getSharedPreferences("search_history", Context.MODE_PRIVATE)
    private val key = "h_$uid"

    fun load(): List<String> = decodeSearchHistory(prefs.getString(key, null))

    fun save(history: List<String>) {
        if (history.isEmpty()) prefs.edit().remove(key).apply() else prefs.edit().putString(key, encodeSearchHistory(history)).apply()
    }
}
