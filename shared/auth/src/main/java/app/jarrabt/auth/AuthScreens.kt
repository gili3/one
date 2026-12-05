package app.jarrabt.auth

import app.jarrabt.core.designsystem.IconLabel
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember

@Composable
private fun ScreenColumn(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

@Composable
private fun Messages(ui: AuthUi) {
    ui.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
    ui.info?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center) }
}

@Composable
private fun Busy(ui: AuthUi) {
    if (ui.busy) CircularProgressIndicator(modifier = Modifier.padding(8.dp))
}

@Composable
fun LoadingScreen() = ScreenColumn { CircularProgressIndicator() }

@Composable
fun MessageScreen(
    title: String?,
    body: String,
    actions: @Composable () -> Unit = {},
) = ScreenColumn {
    title?.let { Text(it, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary) }
    Spacer(Modifier.height(12.dp))
    Text(body, textAlign = TextAlign.Center)
    Spacer(Modifier.height(20.dp))
    actions()
}

@Composable
fun AuthScreen(
    appName: String,
    ui: AuthUi,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String, String) -> Unit,
    onGoogle: () -> Unit,
    onReset: (String) -> Unit,
    allowGuest: Boolean = false,
    onGuest: () -> Unit = {},
) {
    var signup by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    val enabled = !ui.busy

    ScreenColumn {
        Text(appName, style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(if (signup) R.string.auth_signup_title else R.string.auth_signin_title))
        Spacer(Modifier.height(20.dp))

        if (signup) {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true, enabled = enabled,
                label = { Text(stringResource(R.string.field_name)) }, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = email, onValueChange = { email = it }, singleLine = true, enabled = enabled,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            label = { Text(stringResource(R.string.field_email)) }, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = password, onValueChange = { password = it }, singleLine = true, enabled = enabled,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            label = { Text(stringResource(R.string.field_password)) }, modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
        )
        Spacer(Modifier.height(12.dp))
        Messages(ui)
        Busy(ui)
        Button(
            onClick = { if (signup) onSignUp(name, email, password) else onSignIn(email, password) },
            enabled = enabled, modifier = Modifier.fillMaxWidth(),
        ) { IconLabel(if (signup) Icons.Filled.PersonAdd else Icons.AutoMirrored.Filled.Login, stringResource(if (signup) R.string.btn_signup else R.string.btn_signin)) }

        if (!signup) {
            TextButton(onClick = { onReset(email) }, enabled = enabled) { Text(stringResource(R.string.btn_forgot)) }
        }
        Text(stringResource(R.string.or_divider), modifier = Modifier.padding(vertical = 4.dp))
        OutlinedButton(onClick = onGoogle, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Outlined.AccountCircle, stringResource(R.string.btn_google))
        }
        TextButton(onClick = { signup = !signup }, enabled = enabled) {
            Text(stringResource(if (signup) R.string.switch_to_signin else R.string.switch_to_signup))
        }
        if (allowGuest) {
            TextButton(onClick = onGuest, enabled = enabled) { IconLabel(Icons.Outlined.Person, stringResource(R.string.btn_guest)) }
        }
    }
}

@Composable
fun VerifyEmailScreen(
    email: String,
    ui: AuthUi,
    onVerified: () -> Unit,
    onResend: () -> Unit,
    onSignOut: () -> Unit,
) = ScreenColumn {
    Text(stringResource(R.string.verify_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(12.dp))
    Text(stringResource(R.string.verify_body, email), textAlign = TextAlign.Center)
    Spacer(Modifier.height(16.dp))
    Messages(ui)
    Busy(ui)
    Button(onClick = onVerified, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_verified)) }
    OutlinedButton(onClick = onResend, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.btn_resend)) }
    TextButton(onClick = onSignOut) { Text(stringResource(R.string.btn_signout)) }
}

@Composable
fun AccountScreen(session: AuthState.SignedIn, vm: AuthViewModel, showAdminInfo: Boolean = false, header: @Composable () -> Unit = {}) {
    val profile by vm.profile.collectAsStateWithLifecycleCompat()
    val ui by vm.ui.collectAsStateWithLifecycleCompat()
    LaunchedEffect(session.uid) { vm.loadProfile(session.uid) }

    var name by rememberSaveable(profile?.displayName) { mutableStateOf(profile?.displayName ?: session.displayName) }
    var bio by rememberSaveable(profile?.bio) { mutableStateOf(profile?.bio.orEmpty()) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (session.isGuest) {
        ScreenColumn {
            Text(stringResource(R.string.btn_guest), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.guest_banner), textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            Button(onClick = { vm.signOut() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.btn_login_instead))
            }
        }
        return
    }

    ScreenColumn {
        header()
        Text(stringResource(R.string.account_title), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        session.email?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (showAdminInfo) {
            Spacer(Modifier.height(8.dp))
            val roleText = if (session.isSuperAdmin) stringResource(R.string.role_super_admin) else session.role.orEmpty()
            Text(stringResource(R.string.role_label, roleText))
            val perms = if (session.isSuperAdmin) stringResource(R.string.perms_all) else session.perms.joinToString("، ")
            Text(stringResource(R.string.perms_label, perms), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true, enabled = !ui.busy,
            label = { Text(stringResource(R.string.field_name)) }, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = bio, onValueChange = { bio = it }, enabled = !ui.busy, minLines = 2, maxLines = 4,
            label = { Text(stringResource(R.string.field_bio)) }, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Messages(ui)
        Busy(ui)
        Button(onClick = { vm.saveProfile(session.uid, name, bio) }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.Filled.Check, stringResource(R.string.btn_save))
        }
        OutlinedButton(onClick = { vm.signOut() }, enabled = !ui.busy, modifier = Modifier.fillMaxWidth()) {
            IconLabel(Icons.AutoMirrored.Filled.Logout, stringResource(R.string.btn_signout))
        }
        if (!session.isAdmin) {
            TextButton(onClick = { confirmDelete = true }, enabled = !ui.busy) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.btn_delete_account), color = MaterialTheme.colorScheme.error)
            }
        }
    }

    if (confirmDelete) DeleteAccountDialog(vm = vm, onDismiss = { confirmDelete = false })
}

/** The delete-account confirmation (Google Play requirement); shared by the account screen and the user app's settings. */
@Composable
fun DeleteAccountDialog(vm: AuthViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_title)) },
        text = { Text(stringResource(R.string.delete_body)) },
        confirmButton = {
            TextButton(onClick = { onDismiss(); vm.deleteAccount() }) {
                Text(stringResource(R.string.btn_confirm_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } },
    )
}

/** Busy spinner plus the current error/info message of [vm], for screens that host account actions outside [AccountScreen]. */
@Composable
fun AuthStatus(vm: AuthViewModel) {
    val ui by vm.ui.collectAsStateWithLifecycleCompat()
    Messages(ui)
    Busy(ui)
}

@Composable
internal fun rememberContext() = LocalContext.current
