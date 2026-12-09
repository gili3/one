package app.jarrabt.user

import android.content.Context
import app.jarrabt.data.ExperienceDraft
import app.jarrabt.data.draftKey
import app.jarrabt.data.isDraftExpired
import app.jarrabt.data.sanitizeDraft

/**
 * Batch 4: the half-written new experience, kept in a small private preferences file so closing the form, the app or losing the
 * process does not lose it. One draft per account and place; read back only while it is under 30 days old. Not synced anywhere.
 */
class ExperienceDrafts(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("experience_drafts", Context.MODE_PRIVATE)

    fun load(uid: String, placeId: String, nowMillis: Long = System.currentTimeMillis()): ExperienceDraft? {
        val k = draftKey(uid, placeId)
        val savedAt = prefs.getLong("$k.at", 0L)
        if (!prefs.contains("$k.at")) return null
        if (isDraftExpired(savedAt, nowMillis)) { clear(uid, placeId); return null }
        return sanitizeDraft(
            ExperienceDraft(
                rating = prefs.getInt("$k.rating", 0),
                text = prefs.getString("$k.text", "").orEmpty(),
                tags = prefs.getString("$k.tags", "").orEmpty().split(',').filter { it.isNotBlank() },
                visitDateMillis = prefs.getLong("$k.visit", 0L),
                savedAtMillis = savedAt,
            ),
        )
    }

    fun save(uid: String, placeId: String, draft: ExperienceDraft) {
        val k = draftKey(uid, placeId)
        prefs.edit()
            .putInt("$k.rating", draft.rating).putString("$k.text", draft.text).putString("$k.tags", draft.tags.joinToString(","))
            .putLong("$k.visit", draft.visitDateMillis).putLong("$k.at", draft.savedAtMillis)
            .apply()
    }

    fun clear(uid: String, placeId: String) {
        val k = draftKey(uid, placeId)
        prefs.edit().remove("$k.rating").remove("$k.text").remove("$k.tags").remove("$k.visit").remove("$k.at").apply()
    }
}
