package app.jarrabt.user

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.res.stringResource
import app.jarrabt.auth.AuthGate
import app.jarrabt.core.designsystem.JarrabtTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JarrabtTheme {
                AuthGate(appName = stringResource(R.string.app_name), requireAdmin = false) { session, vm ->
                    AccountScope(session.uid) { UpdateGate { MaintenanceGate(isStaff = session.isAdmin) { UserHome(session = session, authVm = vm) } } }
                }
            }
        }
    }
}
