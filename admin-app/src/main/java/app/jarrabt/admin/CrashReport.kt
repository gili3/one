package app.jarrabt.admin

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Crash reporting (A-04). Crashlytics already catches crashes; this adds the errors the app catches and turns into a
 * message, which would otherwise be invisible. Never throws: without google-services.json Firebase is not initialised.
 */
object CrashReport {
    /** Called from Application.onCreate: debug builds do not send reports. */
    fun init(context: Context) {
        val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        runCatching { FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(!debuggable) }
    }

    /** A handled failure: logged locally and sent as a non-fatal event. Only the exception type and stack are sent, not user text. */
    fun record(tag: String, e: Throwable) {
        Log.e(tag, "${e::class.java.simpleName}: ${e.message}", e)
        runCatching {
            val c = FirebaseCrashlytics.getInstance()
            c.setCustomKey("handled_at", tag)
            c.recordException(e)
        }
    }
}
