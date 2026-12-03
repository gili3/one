package app.jarrabt.user

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.jarrabt.data.AppSettingsRepository
import app.jarrabt.data.MaintenanceState
import app.jarrabt.data.maintenanceBlocks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MaintenanceGateUi(val state: MaintenanceState? = null, val checking: Boolean = false)

/** Reads `app_settings/maintenance`. A failed read leaves the state unknown, which never blocks the app. */
class MaintenanceGateViewModel(private val repo: AppSettingsRepository = AppSettingsRepository()) : ViewModel() {
    private val _ui = MutableStateFlow(MaintenanceGateUi())
    val ui: StateFlow<MaintenanceGateUi> = _ui.asStateFlow()

    fun check() {
        if (_ui.value.checking) return
        viewModelScope.launch {
            _ui.update { it.copy(checking = true) }
            try {
                val s = repo.maintenance()
                _ui.update { it.copy(state = s, checking = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(checking = false) }
            }
        }
    }
}

/** Shows [content] unless maintenance mode is on (staff excepted). Re-checked every time the app returns to the foreground. */
@Composable
fun MaintenanceGate(isStaff: Boolean, content: @Composable () -> Unit) {
    val vm: MaintenanceGateViewModel = viewModel()
    val ui by vm.ui.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.check() }
    if (maintenanceBlocks(ui.state, isStaff)) {
        MaintenanceScreen(checking = ui.checking, onRetry = vm::check)
    } else {
        content()
    }
}

@Composable
private fun MaintenanceScreen(checking: Boolean, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Build, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
        Text(stringResource(R.string.maint_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Text(stringResource(R.string.maint_body), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (checking) CircularProgressIndicator() else Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
    }
}
