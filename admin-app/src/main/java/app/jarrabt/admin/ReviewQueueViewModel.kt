package app.jarrabt.admin

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.mergePage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Which waiting items the tab lists; [kind] is the Firestore `kind` (null = both). */
enum class ReviewFilter(val kind: String?) { ALL(null), COMMENTS(REVIEW_KIND_COMMENT), AVATARS(REVIEW_KIND_AVATAR) }

data class ReviewQueueUi(
    val filter: ReviewFilter = ReviewFilter.ALL,
    val items: List<ReviewItem> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    /** True once the last page was loaded (nothing more to fetch). */
    val endReached: Boolean = false,
    val busyId: String? = null,
    @StringRes val error: Int? = null,
)

class ReviewQueueViewModel(
    private val repo: ReviewQueueSource,
    private val currentUid: () -> String? = { FirebaseAuth.getInstance().currentUser?.uid },
) : ViewModel() {
    constructor() : this(ReviewQueueRepository())

    /** Staff cannot review their own content (the server refuses it with `self_review`), so the tab shows no decision buttons for it. */
    fun isOwn(item: ReviewItem): Boolean = currentUid()?.let { it == item.userId } ?: false

    private val _ui = MutableStateFlow(ReviewQueueUi())
    val ui: StateFlow<ReviewQueueUi> = _ui.asStateFlow()
    private var generation = 0 // late answers of a previous filter or reload are dropped
    private var cursor: DocumentSnapshot? = null

    init { load() }

    fun select(filter: ReviewFilter) {
        if (filter == _ui.value.filter) return
        _ui.update { it.copy(filter = filter, items = emptyList(), endReached = false) }
        load()
    }

    /** Reloads the first page (oldest first, so nothing waits behind a long tail). */
    fun load() {
        val gen = ++generation
        val kind = _ui.value.filter.kind
        cursor = null
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, loadingMore = false, error = null) }
            try {
                val page = repo.page(kind)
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
                val page = repo.page(s.filter.kind, after)
                if (gen == generation) {
                    cursor = page.cursor
                    _ui.update { it.copy(items = mergePage(it.items, page.items) { i -> i.id }, loadingMore = false, endReached = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
            }
        }
    }

    /** The moderator saw the content and it stays as it is. */
    fun keep(item: ReviewItem) = decide(item, "keep", "")

    /** Hides the comment, or takes the picture off the profile. A reason is required (it goes to the audit log). */
    fun remove(item: ReviewItem, reason: String) { if (reason.isNotBlank()) decide(item, "remove", reason.trim()) }

    private fun decide(item: ReviewItem, decision: String, reason: String) {
        if (_ui.value.busyId != null) return
        viewModelScope.launch {
            _ui.update { it.copy(busyId = item.id, error = null) }
            try {
                repo.decide(item, decision, reason)
                _ui.update { s -> s.copy(items = s.items.filterNot { it.id == item.id }, busyId = null) }
            } catch (ex: CancellationException) {
                throw ex
            } catch (ex: Exception) {
                val failure = classifyCallable(ex)
                val msg = reviewErrorFor(failure)
                _ui.update { s ->
                    // An item that is gone has nothing left to decide: it leaves the list; any other failure keeps it.
                    s.copy(busyId = null, error = msg, items = if (failure == CallableFailure.NOT_FOUND) s.items.filterNot { it.id == item.id } else s.items)
                }
                if (failure == CallableFailure.STALE) load() // show the new version of the content
            }
        }
    }
}

/** The message a failed review decision shows (the server's codes are set in `reviewQueueItem`, reviewQueueLogic.ts). */
@StringRes
internal fun reviewErrorFor(failure: CallableFailure): Int = when (failure) {
    CallableFailure.STALE -> R.string.err_review_changed // the content changed after the list was loaded
    CallableFailure.NOT_FOUND -> R.string.err_review_done // someone decided it, or it was edited, hidden or deleted
    CallableFailure.SELF_REVIEW -> R.string.err_own_content
    CallableFailure.GOOGLE_ONLY -> R.string.err_google_only
    CallableFailure.DENIED -> R.string.err_no_permission
    else -> R.string.err_save
}
