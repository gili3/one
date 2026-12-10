package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExploreRepository
import app.jarrabt.data.ExploreSort
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One list of Explore (one per sort): what has been read and where it stands. */
data class ExploreList(
    val items: List<Experience> = emptyList(),
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val end: Boolean = false,
    val error: Boolean = false,
)

data class ExploreUi(val sort: ExploreSort = ExploreSort.TOP, val lists: Map<ExploreSort, ExploreList> = emptyMap()) {
    val current: ExploreList get() = lists[sort] ?: ExploreList()
}

/** edit.md §5: «الأكثر إعجاباً» (server ranking, cached 10 minutes) and «الأحدث». Each sort keeps its own list so switching back is instant. */
class ExploreViewModel(private val repo: ExploreRepository = ExploreRepository()) : ViewModel() {
    private val _ui = MutableStateFlow(ExploreUi())
    val ui: StateFlow<ExploreUi> = _ui.asStateFlow()
    private val jobs = HashMap<ExploreSort, Job>()
    private val offsets = HashMap<ExploreSort, Int>()
    private val cursors = HashMap<ExploreSort, DocumentSnapshot?>()

    init { loadMore() }

    fun select(sort: ExploreSort) {
        if (_ui.value.sort == sort) return
        _ui.update { it.copy(sort = sort) }
        loadMore()
    }

    /** Pull to refresh: forget the cached ranking and start every list again. */
    fun refresh() {
        jobs.values.forEach { it.cancel() }
        jobs.clear(); offsets.clear(); cursors.clear()
        repo.invalidate()
        _ui.update { it.copy(lists = emptyMap()) }
        loadMore()
    }

    /**
     * Next page of the open sort. A page whose items were all dropped (no longer eligible) reads on, so the end of a page is never a dead
     * end. After a failure it waits for [manual] (the retry button), so a dead connection cannot loop.
     */
    fun loadMore(manual: Boolean = false) {
        val sort = _ui.value.sort
        val cur = _ui.value.current
        if (cur.loading || cur.end) return
        if (cur.error && !manual) return
        set(sort) { it.copy(loading = true, error = false) }
        jobs[sort] = viewModelScope.launch {
            try {
                var added: List<Experience> = emptyList()
                var end = false
                var rounds = 0
                while (added.isEmpty() && !end && rounds++ < MAX_ROUNDS) {
                    val page = if (sort == ExploreSort.TOP) repo.top(offsets[sort] ?: 0, cursors[sort]) else repo.latest(cursors[sort])
                    page.nextOffset?.let { offsets[sort] = it }
                    cursors[sort] = page.cursor ?: cursors[sort]
                    end = page.endReached
                    val known = _ui.value.lists[sort]?.items?.mapTo(HashSet()) { it.id }.orEmpty()
                    added = page.items.filter { it.id !in known }
                }
                set(sort) { it.copy(items = it.items + added, loading = false, loaded = true, end = end) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("explore.load", e)
                set(sort) { it.copy(loading = false, error = true) }
            }
        }
    }

    private fun set(sort: ExploreSort, change: (ExploreList) -> ExploreList) =
        _ui.update { it.copy(lists = it.lists + (sort to change(it.lists[sort] ?: ExploreList()))) }

    private companion object { const val MAX_ROUNDS = 4 }
}
