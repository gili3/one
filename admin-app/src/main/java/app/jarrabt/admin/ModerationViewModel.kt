package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.mergePage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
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
    val loadingMore: Boolean = false,
    /** True once the last page was loaded (nothing more to fetch). */
    val endReached: Boolean = false,
    val busyId: String? = null,
    @StringRes val error: Int? = null,
)

class ModerationViewModel(
    private val repo: ModerationSource,
    private val currentUid: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid },
) : ViewModel() {
    constructor() : this(ModerationRepository())

    /** Staff cannot decide their own experience (the server rejects it with `self_review`), so the tab shows no decision buttons for it. */
    fun isOwn(e: Experience): Boolean = currentUid()?.let { it == e.userId } ?: false

    private val _ui = MutableStateFlow(ModerationUi())
    val ui: StateFlow<ModerationUi> = _ui.asStateFlow()
    private var generation = 0 // late answers of a previous filter are dropped
    private var cursor: DocumentSnapshot? = null

    init { load() }

    fun select(filter: ModerationFilter) {
        if (filter == _ui.value.filter) return
        _ui.update { it.copy(filter = filter, items = emptyList(), endReached = false) }
        load()
    }

    /** Reloads the first page (the waiting queue shows the oldest item first). */
    fun load() {
        val gen = ++generation
        val status = _ui.value.filter.status
        cursor = null
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, loadingMore = false, error = null) }
            try {
                val page = repo.byStatus(status)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(items = page.items, loading = false, endReached = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    /** Appends the next page; a late answer of a previous filter or reload is dropped. */
    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.endReached) return
        val after = cursor ?: return
        val gen = generation
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, error = null) }
            try {
                val page = repo.byStatus(s.filter.status, after)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(items = mergePage(it.items, page.items) { e -> e.id }, loadingMore = false, endReached = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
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
                repo.decide(e.id, decision, reason, e.updatedAtSeconds, e.updatedAtNanos)
                // Whatever the decision, the item leaves the list it was in.
                _ui.update { s -> s.copy(items = s.items.filterNot { it.id == e.id }, busyId = null) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                val failure = classifyCallable(ex)
                val msg = when (failure) {
                    CallableFailure.STALE -> R.string.err_exp_changed // the author edited after the list was loaded
                    CallableFailure.SELF_REVIEW -> R.string.err_own_experience
                    CallableFailure.GOOGLE_ONLY -> R.string.err_google_only
                    CallableFailure.DENIED -> R.string.err_no_permission
                    else -> R.string.err_save
                }
                _ui.update { it.copy(busyId = null, error = msg) }
                if (failure == CallableFailure.STALE) load() // show the author's new version
            }
        }
    }
}
