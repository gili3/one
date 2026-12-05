package app.jarrabt.auth

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun <T> StateFlow<T>.collectAsStateWithLifecycleCompat(): State<T> = collectAsStateWithLifecycle()

/**
 * Shows sign-in / verification / role gate, and calls [content] once the user is fully signed in
 * (and an admin, when [requireAdmin] is true).
 */
@Composable
fun AuthGate(
    appName: String,
    requireAdmin: Boolean,
    content: @Composable (session: AuthState.SignedIn, vm: AuthViewModel) -> Unit,
) {
    val context = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.background) {
        if (FirebaseApp.getApps(context).isEmpty()) {
            MessageScreen(title = appName, body = stringResource(R.string.firebase_missing))
            return@Surface
        }
        val vm: AuthViewModel = viewModel()
        val state by vm.state.collectAsStateWithLifecycle()
        val ui by vm.ui.collectAsStateWithLifecycle()

        when (val s = state) {
            AuthState.Loading -> LoadingScreen()
            AuthState.SignedOut -> AuthScreen(
                appName = appName, ui = ui,
                onSignIn = vm::signIn, onSignUp = vm::signUp,
                onGoogle = { vm.google(context) }, onReset = vm::resetPassword,
                allowGuest = !requireAdmin, onGuest = vm::guest,
            )
            is AuthState.NeedsVerification -> VerifyEmailScreen(
                email = s.email, ui = ui,
                onVerified = vm::checkVerified, onResend = vm::resendVerification, onSignOut = vm::signOut,
            )
            is AuthState.SignedIn -> if (requireAdmin && !s.isAdmin) {
                MessageScreen(
                    title = stringResource(R.string.no_admin_title),
                    body = stringResource(R.string.no_admin_body),
                ) {
                    Button(onClick = vm::refreshClaims) { Text(stringResource(R.string.btn_refresh)) }
                    OutlinedButton(onClick = vm::signOut) { Text(stringResource(R.string.btn_signout)) }
                }
            } else {
                content(s, vm)
            }
        }
    }
}
