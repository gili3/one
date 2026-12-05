package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.AppSettingsRepository
import app.jarrabt.data.MaintenanceSource
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MaintenanceUi(
    /** Null until the first successful read, so the switch is not shown in a guessed position. */
    val enabled: Boolean? = null,
    val loading: Boolean = true,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
)

/** «وضع الصيانة»: reads and flips `app_settings/maintenance` (needs `settings.write`). */
class MaintenanceViewModel(private val repo: MaintenanceSource) : ViewModel() {
    constructor() : this(AppSettingsRepository())

    private val _ui = MutableStateFlow(MaintenanceUi())
    val ui: StateFlow<MaintenanceUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val s = repo.maintenance()
                _ui.update { it.copy(enabled = s.enabled, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun set(enabled: Boolean, staffUid: String) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null) }
            try {
                repo.setMaintenance(enabled, staffUid)
                _ui.update { it.copy(busy = false, enabled = enabled) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val denied = e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                _ui.update { it.copy(busy = false, error = if (denied) R.string.err_no_permission else R.string.err_save) }
            }
        }
    }
}
