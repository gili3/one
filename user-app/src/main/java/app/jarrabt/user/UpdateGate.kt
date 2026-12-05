package app.jarrabt.user

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.AppSettingsRepository
import app.jarrabt.data.VersionPolicy
import app.jarrabt.data.updateRequired
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Reads `app_settings/versions`. A failed read leaves the policy unknown, which never blocks the app. */
class UpdateGateViewModel(private val repo: AppSettingsRepository = AppSettingsRepository()) : ViewModel() {
    private val _policy = MutableStateFlow<VersionPolicy?>(null)
    val policy: StateFlow<VersionPolicy?> = _policy.asStateFlow()
    private var checking = false

    fun check() {
        if (checking) return
        checking = true
        viewModelScope.launch {
            try {
                _policy.value = repo.versions()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // keep what was known; unknown never blocks
            } finally {
                checking = false
            }
        }
    }
}

/** Shows an update screen instead of the app while this build is older than the minimum set for it. Re-checked on every return to the foreground. */
@Composable
fun UpdateGate(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val vm: UpdateGateViewModel = viewModel()
    val policy by vm.policy.collectAsStateWithLifecycle()
    val installed = remember { installedVersionCode(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.check() }
    if (updateRequired(policy, installed)) UpdateScreen(onUpdate = { openStore(context) }) else content()
}

private fun installedVersionCode(context: Context): Long =
    runCatching { PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)) }.getOrDefault(Long.MAX_VALUE)

private fun openStore(context: Context) {
    val pkg = context.packageName
    fun view(uri: String) = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(view("market://details?id=$pkg"))
    } catch (e: ActivityNotFoundException) {
        runCatching { context.startActivity(view("https://play.google.com/store/apps/details?id=$pkg")) }
    }
}

@Composable
private fun UpdateScreen(onUpdate: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text(stringResource(R.string.update_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(stringResource(R.string.update_body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onUpdate) { Text(stringResource(R.string.update_btn)) }
    }
}
