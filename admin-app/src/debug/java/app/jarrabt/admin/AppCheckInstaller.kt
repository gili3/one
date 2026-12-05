package app.jarrabt.admin

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds use the App Check debug provider: on first run it logs a debug token (tag "DebugAppCheckProvider")
 * that must be registered once in Firebase console → App Check → Apps → Manage debug tokens.
 */
object AppCheckInstaller {
    fun install() {
        runCatching {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
        } // no google-services.json (fork/CI without secrets): Firebase is not initialised, nothing to protect
    }
}
