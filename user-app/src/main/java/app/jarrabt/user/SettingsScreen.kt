package app.jarrabt.user

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.jarrabt.auth.AuthState
import app.jarrabt.auth.AuthStatus
import app.jarrabt.auth.AuthViewModel
import app.jarrabt.auth.DeleteAccountDialog
import app.jarrabt.data.SettingsItem
import app.jarrabt.data.SettingsSectionId
import app.jarrabt.data.privacyPolicyUrl
import app.jarrabt.data.settingsSections
import com.google.firebase.FirebaseApp
import app.jarrabt.auth.R as AuthR

/**
 * «الإعدادات» (opened from the gear of «حسابي»): مساهماتي · الخصوصية والأمان · الحساب.
 * Every row reuses an existing screen or component; sign out and delete account (with its confirmation) come from the shared auth module.
 * Back returns to «حسابي»; the sub-screens opened from here return to this screen.
 */
@Composable
fun SettingsScreen(
    session: AuthState.SignedIn,
    authVm: AuthViewModel,
    onBack: () -> Unit,
    onSuggest: () -> Unit,
    onMine: () -> Unit,
    onBlocked: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val ui by authVm.ui.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var linkError by remember { mutableStateOf(false) }

    fun openPrivacy() {
        val url = privacyPolicyUrl(runCatching { FirebaseApp.getInstance().options.projectId }.getOrNull())
        val opened = url != null && try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
        linkError = !opened
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.btn_back))
            }
            Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            settingsSections(isGuest = session.isGuest, canDeleteAccount = !session.isAdmin).forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(sectionTitle(section.id)), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    Card(shape = RoundedCornerShape(18.dp)) {
                        section.items.forEachIndexed { i, item ->
                            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            val destructive = item == SettingsItem.DELETE_ACCOUNT
                            SettingsRow(
                                icon = icon(item), label = stringResource(label(item)), enabled = !ui.busy, destructive = destructive,
                                showChevron = item != SettingsItem.SIGN_OUT && !destructive,
                            ) {
                                when (item) {
                                    SettingsItem.SUGGEST_PLACE -> onSuggest()
                                    SettingsItem.MY_SUGGESTIONS -> onMine()
                                    SettingsItem.BLOCKED_USERS -> onBlocked()
                                    SettingsItem.PRIVACY_POLICY -> openPrivacy()
                                    SettingsItem.SIGN_OUT -> authVm.signOut()
                                    SettingsItem.DELETE_ACCOUNT -> confirmDelete = true
                                }
                            }
                        }
                    }
                }
            }
            if (linkError) {
                Text(stringResource(R.string.settings_privacy_error), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            AuthStatus(authVm)
        }
    }
    if (confirmDelete) DeleteAccountDialog(vm = authVm, onDismiss = { confirmDelete = false })
}

private fun sectionTitle(id: SettingsSectionId): Int = when (id) {
    SettingsSectionId.CONTRIBUTIONS -> R.string.settings_group_contrib
    SettingsSectionId.PRIVACY_SAFETY -> R.string.settings_group_privacy
    SettingsSectionId.ACCOUNT -> R.string.settings_group_account
}

private fun label(item: SettingsItem): Int = when (item) {
    SettingsItem.SUGGEST_PLACE -> R.string.sug_entry
    SettingsItem.MY_SUGGESTIONS -> R.string.sug_mine
    SettingsItem.BLOCKED_USERS -> R.string.blocked_title
    SettingsItem.PRIVACY_POLICY -> R.string.settings_privacy_policy
    SettingsItem.SIGN_OUT -> AuthR.string.btn_signout
    SettingsItem.DELETE_ACCOUNT -> AuthR.string.btn_delete_account
}

private fun icon(item: SettingsItem): ImageVector = when (item) {
    SettingsItem.SUGGEST_PLACE -> Icons.Outlined.AddLocationAlt
    SettingsItem.MY_SUGGESTIONS -> Icons.AutoMirrored.Outlined.ListAlt
    SettingsItem.BLOCKED_USERS -> Icons.Outlined.Block
    SettingsItem.PRIVACY_POLICY -> Icons.Outlined.PrivacyTip
    SettingsItem.SIGN_OUT -> Icons.AutoMirrored.Filled.Logout
    SettingsItem.DELETE_ACCOUNT -> Icons.Outlined.Delete
}

@Composable
private fun SettingsRow(icon: ImageVector, label: String, enabled: Boolean, destructive: Boolean, showChevron: Boolean, onClick: () -> Unit) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (destructive) tint else MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint, modifier = Modifier.weight(1f))
        if (showChevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
