package app.jarrabt.admin

import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

/** Release builds attest through Play Integrity (the app must be distributed via Google Play, or tested through an internal track). */
object AppCheckInstaller {
    fun install() {
        runCatching {
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
        }
    }
}
