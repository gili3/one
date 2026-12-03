package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import com.google.firebase.functions.FirebaseFunctionsException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which experiences the tab lists; the value is the Firestore `status`. */
enum class ModerationFilter(val status: String) { PENDING("pending"), PUBLISHED("approved"), REJECTED("rejected"), HIDDEN("hidden") }

data class ModerationUi(
    val filter: ModerationFilter = ModerationFilter.PENDING,
    val items: List<Experience> = emptyList(),
    val loading: Boolean = true,
    val busyId: String? = null,
    @StringRes val error: Int? = null,
)

class ModerationViewModel(private val repo: ModerationRepository) : ViewModel() {
    constructor() : this(ModerationRepository())

    private val _ui = MutableStateFlow(ModerationUi())
    val ui: StateFlow<ModerationUi> = _ui.asStateFlow()
    private var generation = 0 // late answers of a previous filter are dropped

    init { load() }

    fun select(filter: ModerationFilter) {
        if (filter == _ui.value.filter) return
        _ui.update { it.copy(filter = filter, items = emptyList()) }
        load()
    }

    fun load() {
        val gen = ++generation
        val status = _ui.value.filter.status
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val list = repo.byStatus(status)
                if (gen == generation) _ui.update { it.copy(items = list, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun approve(e: Experience) = decide(e, "approved", "")
    fun reject(e: Experience, reason: String) { if (reason.isNotBlank()) decide(e, "rejected", reason.trim()) }

    /** Takes a published experience down (it no longer counts in the place rating and leaves every feed). */
    fun hide(e: Experience, reason: String) { if (reason.isNotBlank()) decide(e, "hidden", reason.trim()) }

    /** Puts a hidden or rejected experience back online (moderator changed their mind). */
    fun republish(e: Experience) = decide(e, "approved", "")

    private fun decide(e: Experience, decision: String, reason: String) {
        if (_ui.value.busyId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busyId = e.id, error = null) }
            try {
                repo.decide(e.id, decision, reason)
                // Whatever the decision, the item leaves the list it was in.
                _ui.update { s -> s.copy(items = s.items.filterNot { it.id == e.id }, busyId = null) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                val denied = ex is FirebaseFunctionsException && ex.code == FirebaseFunctionsException.Code.PERMISSION_DENIED
                _ui.update { it.copy(busyId = null, error = if (denied) R.string.err_no_permission else R.string.err_save) }
            }
        }
    }
}
