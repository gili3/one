package app.jarrabt.user

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import app.jarrabt.auth.AuthGate
import app.jarrabt.core.designsystem.JarrabtTheme
import app.jarrabt.data.ShareTarget
import app.jarrabt.data.findShareTarget
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    /** T24: the place or event a shared link asked for; cleared by [UserHome] once it has opened it. */
    private var link by mutableStateOf<ShareTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // After a rotation or process restart the original intent is delivered again: only a fresh launch opens its link.
        if (savedInstanceState == null) link = linkOf(intent)
        setContent {
            JarrabtTheme {
              WelcomeGate {
                AuthGate(appName = stringResource(R.string.app_name), requireAdmin = false) { session, vm ->
                    AccountScope(session.uid) {
                        UpdateGate {
                            MaintenanceGate(isStaff = session.isAdmin) {
                                UserHome(session = session, authVm = vm, link = link, onLinkConsumed = { link = null })
                            }
                        }
                    }
                }
              }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        linkOf(intent)?.let { link = it }
    }

    private fun linkOf(intent: Intent?): ShareTarget? {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return null
        return findShareTarget(uri.toString(), BuildConfig.LINK_HOST)
    }
}
