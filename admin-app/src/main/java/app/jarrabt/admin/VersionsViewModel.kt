package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.AppSettingsRepository
import app.jarrabt.data.VersionsSource
import app.jarrabt.data.minVersionNeedsConfirm
import app.jarrabt.data.parseMinVersion
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class VersionsUi(
    /** Null until the first successful read, so the saved value is never shown from a guess. */
    val current: Long? = null,
    val input: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    /** The value waiting for the admin's confirmation because it raises the minimum (locks out older builds). */
    val pendingConfirm: Long? = null,
    @StringRes val error: Int? = null,
)

/** «الحد الأدنى للإصدار»: reads and sets `app_settings/versions.minUserVersionCode` (needs `settings.write`). */
class VersionsViewModel(private val repo: VersionsSource) : ViewModel() {
    constructor() : this(AppSettingsRepository())

    private val _ui = MutableStateFlow(VersionsUi())
    val ui: StateFlow<VersionsUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val v = repo.versions().minUserVersionCode
                _ui.update { it.copy(current = v, input = v.toString(), loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun onInput(text: String) = _ui.update { it.copy(input = text.take(10), error = null) }

    /** Validates the field; a raise waits for [confirm], anything else (lower or same) is saved at once. */
    fun save(staffUid: String) {
        val s = _ui.value
        val current = s.current ?: return
        if (s.busy) return
        val code = parseMinVersion(s.input)
        if (code == null) { _ui.update { it.copy(error = R.string.sys_version_invalid) }; return }
        if (code == current) return
        if (minVersionNeedsConfirm(current, code)) _ui.update { it.copy(pendingConfirm = code) } else write(code, staffUid)
    }

    fun confirm(staffUid: String) {
        val code = _ui.value.pendingConfirm ?: return
        _ui.update { it.copy(pendingConfirm = null) }
        write(code, staffUid)
    }

    fun cancelConfirm() = _ui.update { it.copy(pendingConfirm = null) }

    private fun write(code: Long, staffUid: String) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null) }
            try {
                repo.setMinUserVersion(code, staffUid)
                _ui.update { it.copy(busy = false, current = code, input = code.toString()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val denied = e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                _ui.update { it.copy(busy = false, error = if (denied) R.string.err_no_permission else R.string.err_save) }
            }
        }
    }
}
