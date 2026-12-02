package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuditUi(
    val entries: List<AuditEntry> = emptyList(),
    val loading: Boolean = true,
    @StringRes val error: Int? = null,
)

class AuditViewModel(private val repo: StaffRepository) : ViewModel() {
    constructor() : this(StaffRepository())

    private val _ui = MutableStateFlow(AuditUi())
    val ui: StateFlow<AuditUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                _ui.update { it.copy(entries = repo.audit(), loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }
}
