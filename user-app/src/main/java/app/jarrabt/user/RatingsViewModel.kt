package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RatingsUi(
    val place: Place? = null,
    /** null = all stars. */
    val star: Int? = null,
    val topFirst: Boolean = false,
    val items: List<Experience> = emptyList(),
    val loading: Boolean = true,
    val endReached: Boolean = false,
    @StringRes val error: Int? = null,
)

/** Ratings of one place: the stars histogram (from the place aggregates) plus the experiences filtered by star. */
class RatingsViewModel(
    private val placeId: String,
    private val places: PlacesRepository = PlacesRepository(),
    private val experiences: ExperiencesRepository = ExperiencesRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(RatingsUi())
    val ui: StateFlow<RatingsUi> = _ui.asStateFlow()
    private var cursor: DocumentSnapshot? = null
    private var generation = 0 // bumped on every filter change so late responses of the old filter are dropped

    init {
        viewModelScope.launch {
            val place = runCatching { places.place(placeId) }.getOrNull()
            _ui.update { it.copy(place = place) }
        }
        loadMore()
    }

    fun selectStar(star: Int?) {
        if (star == _ui.value.star) return
        reset(_ui.value.copy(star = star))
    }

    fun setTopFirst(top: Boolean) {
        if (top == _ui.value.topFirst) return
        reset(_ui.value.copy(topFirst = top))
    }

    fun retry() = reset(_ui.value)

    private fun reset(base: RatingsUi) {
        cursor = null
        generation++
        _ui.value = base.copy(items = emptyList(), endReached = false, loading = false, error = null)
        loadMore()
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading && s.items.isNotEmpty()) return
        if (s.endReached) return
        val gen = generation
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val page = experiences.forPlaceRated(placeId, s.star, s.topFirst, cursor)
                if (gen != generation) return@launch
                cursor = page.cursor
                _ui.update { it.copy(items = it.items + page.items, loading = false, endReached = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("ratings.load", e)
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }
}
