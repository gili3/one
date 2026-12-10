package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.Experience
import app.jarrabt.data.HOME_LIST_CAP
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LatestExperiencesUi(
    val items: List<Experience> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    val loadingMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val endReached: Boolean = false,
)

/** «عرض الكل» of the newest experiences: the approved feed, newest first, cursor paging (a new post during browsing never repeats an item). */
class LatestExperiencesViewModel(private val repo: ExperiencesRepository = ExperiencesRepository()) : ViewModel() {
    private val _ui = MutableStateFlow(LatestExperiencesUi())
    val ui: StateFlow<LatestExperiencesUi> = _ui.asStateFlow()
    private var cursor: DocumentSnapshot? = null
    private var job: Job? = null

    init { reload() }

    fun reload() {
        job?.cancel()
        cursor = null
        job = viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false, loadingMore = false, loadMoreFailed = false, endReached = false) }
            try {
                val page = repo.feed(top = false, cursor = null)
                cursor = page.cursor
                _ui.update { it.copy(items = page.items, loading = false, endReached = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("latest.all", e)
                _ui.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    /** After a failure it stops by itself (a dead connection must not loop) and waits for the retry button, which passes [manual]. */
    fun loadMore(manual: Boolean = false) {
        val s = _ui.value
        if (s.loading || s.failed || s.loadingMore || s.endReached) return
        if (s.loadMoreFailed && !manual) return
        job = viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, loadMoreFailed = false) }
            try {
                val page = repo.feed(top = false, cursor = cursor)
                cursor = page.cursor ?: cursor
                _ui.update { u ->
                    val known = u.items.mapTo(HashSet<String>()) { it.id }
                    u.copy(items = u.items + page.items.filter { it.id !in known }, loadingMore = false, endReached = page.endReached)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("latest.more", e)
                _ui.update { it.copy(loadingMore = false, loadMoreFailed = true) }
            }
        }
    }
}

data class HomePlacesListUi(
    val places: List<Place> = emptyList(),
    val categoryNames: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val failed: Boolean = false,
)

/** «عرض الكل» of the top-rated places or the new places of the home city (the same rules as the strips, up to [HOME_LIST_CAP] places read). */
class HomePlacesListViewModel(private val kind: HomeList, private val cityId: String?, private val repo: PlacesRepository = PlacesRepository()) : ViewModel() {
    private val _ui = MutableStateFlow(HomePlacesListUi())
    val ui: StateFlow<HomePlacesListUi> = _ui.asStateFlow()
    private var job: Job? = null

    init { load() }

    fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false) }
            try {
                val categories = repo.categories()
                // The city the home screen was showing; when it is not known (or no longer active) the first active city, as the home does.
                val cities = repo.cities()
                val city = cities.firstOrNull { it.id == cityId } ?: cities.firstOrNull()
                val places = when {
                    city == null -> emptyList()
                    kind == HomeList.TOP_RATED -> repo.topRated(city.id, HOME_LIST_CAP)
                    else -> repo.newPlaces(city.id, HOME_LIST_CAP)
                }
                _ui.update { it.copy(places = places, categoryNames = categories.associate { c -> c.id to c.name }, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("home.places.all", e)
                _ui.update { it.copy(loading = false, failed = true) }
            }
        }
    }
}
