package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class StaffUi(
    val staff: List<StaffMember> = emptyList(),
    val loading: Boolean = true,
    val found: FoundUser? = null,
    val busy: Boolean = false,
    @StringRes val info: Int? = null,
    @StringRes val error: Int? = null,
)

class StaffViewModel(private val repo: StaffRepository) : ViewModel() {
    constructor() : this(StaffRepository())

    private val _ui = MutableStateFlow(StaffUi())
    val ui: StateFlow<StaffUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                _ui.update { it.copy(staff = repo.staff(), loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun search(email: String) {
        if (email.isBlank() || _ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, found = null, error = null, info = null) }
            try {
                val u = repo.findByEmail(email)
                _ui.update { it.copy(busy = false, found = u) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val notFound = e is FirebaseFunctionsException && e.code == FirebaseFunctionsException.Code.NOT_FOUND
                _ui.update { it.copy(busy = false, error = if (notFound) R.string.staff_not_found else errorFor(e)) }
            }
        }
    }

    fun grant(uid: String, role: String) = mutate { repo.setRole(uid, role) }
    fun revoke(uid: String) = mutate { repo.removeRole(uid) }

    private fun mutate(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null) }
            try {
                block()
                _ui.update { it.copy(busy = false, found = null, info = R.string.rep_done) }
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = errorFor(e)) }
            }
        }
    }

    private fun errorFor(e: Exception): Int =
        if (e is FirebaseFunctionsException && e.code == FirebaseFunctionsException.Code.PERMISSION_DENIED) R.string.err_no_permission
        else R.string.err_save
}
