package app.jarrabt.user

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

/** Event names (Firebase allows letters, digits and underscore, starting with a letter, up to 40 characters). */
object AnalyticsEvent {
    const val SEARCH = "locway_search"
    const val PLACE_OPEN = "locway_place_open"
    const val EXPERIENCE_SUBMIT = "locway_experience_submit"
    const val UPLOAD_OK = "locway_upload_ok"
    const val UPLOAD_FAILED = "locway_upload_failed"
}

/** Coarse size of a search text, so the funnel is measurable without ever sending what the person typed. */
fun searchLengthBucket(query: String): String = when (query.trim().length) {
    0 -> "empty"
    in 1..3 -> "short"
    in 4..10 -> "medium"
    else -> "long"
}

/** Kind of an upload error for reports: the exception class only, never its message (which can hold user text or paths). */
fun uploadErrorKind(e: Throwable): String = when (e) {
    is com.google.firebase.storage.StorageException -> "storage_${e.errorCode}"
    is com.google.firebase.firestore.FirebaseFirestoreException -> "firestore_${e.code.name.lowercase()}"
    else -> e.javaClass.simpleName.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "unknown" }
}.take(MAX_PARAM_VALUE)

const val MAX_PARAM_VALUE = 100
const val MAX_PARAM_NAME = 40

/** A parameter name Firebase accepts, or null when it would be dropped. Applied before sending so a bad name is caught in tests. */
fun validParamName(name: String): String? =
    name.takeIf { it.length in 1..MAX_PARAM_NAME && it[0].isLetter() && it.all { c -> c.isLetterOrDigit() || c == '_' } }

/**
 * Product analytics. No user text, names or ids of people are ever sent; only counts, buckets and place ids.
 * Never throws: without google-services.json Firebase is not initialised, and a failure here must not affect the app.
 */
object Analytics {
    @Volatile private var appContext: Context? = null

    fun init(context: Context) { appContext = context.applicationContext }

    fun log(event: String, params: Map<String, Any> = emptyMap()) {
        val context = appContext ?: return
        runCatching {
            val bundle = Bundle()
            params.forEach { (k, v) ->
                val name = validParamName(k) ?: return@forEach
                when (v) {
                    is Int -> bundle.putLong(name, v.toLong())
                    is Long -> bundle.putLong(name, v)
                    is Boolean -> bundle.putLong(name, if (v) 1L else 0L)
                    else -> bundle.putString(name, v.toString().take(MAX_PARAM_VALUE))
                }
            }
            FirebaseAnalytics.getInstance(context).logEvent(event, bundle)
        }
    }
}
