package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class FeedMode { ALL, NEARBY, TOP }

const val FEED_NEARBY_RADIUS_M = 3000.0

data class FeedUi(
    val mode: FeedMode = FeedMode.ALL,
    val items: List<Experience> = emptyList(),
    val loading: Boolean = false,
    val endReached: Boolean = false,
    val needsLocation: Boolean = false,
    @StringRes val error: Int? = null,
)

class FeedViewModel(private val repo: ExperiencesRepository) : ViewModel() {
    constructor() : this(ExperiencesRepository())

    private val _ui = MutableStateFlow(FeedUi())
    val ui: StateFlow<FeedUi> = _ui.asStateFlow()
    private var cursor: DocumentSnapshot? = null
    private var lastLocation: Pair<Double, Double>? = null
    private var loadJob: Job? = null // cancelled on mode change/refresh so old-mode results never leak into the new list

    init { loadMore() }

    fun selectMode(mode: FeedMode) {
        if (mode == _ui.value.mode && !_ui.value.needsLocation) return
        loadJob?.cancel()
        cursor = null
        _ui.value = FeedUi(mode = mode, needsLocation = mode == FeedMode.NEARBY && lastLocation == null)
        when {
            mode != FeedMode.NEARBY -> loadMore()
            lastLocation != null -> lastLocation?.let { (la, ln) -> setLocation(la, ln) }
        }
    }

    fun refresh() {
        loadJob?.cancel()
        cursor = null
        val m = _ui.value.mode
        _ui.value = FeedUi(mode = m, needsLocation = m == FeedMode.NEARBY && lastLocation == null)
        if (m != FeedMode.NEARBY) loadMore() else lastLocation?.let { (la, ln) -> setLocation(la, ln) }
    }

    /** Called when the user's position is known (or null/denied → keeps the "needs location" notice). */
    fun setLocation(lat: Double, lng: Double) {
        lastLocation = lat to lng
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, needsLocation = false, error = null) }
            try {
                val found = repo.nearby(lat, lng, FEED_NEARBY_RADIUS_M)
                _ui.update { it.copy(items = found, loading = false, endReached = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.endReached || s.mode == FeedMode.NEARBY) return
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val page = repo.feed(top = s.mode == FeedMode.TOP, cursor = cursor)
                cursor = page.cursor
                _ui.update { it.copy(items = it.items + page.items, loading = false, endReached = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }
}
