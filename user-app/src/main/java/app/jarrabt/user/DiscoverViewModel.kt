package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceSort
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.Taxon
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUi(
    val cities: List<Taxon> = emptyList(),
    val categories: List<Taxon> = emptyList(),
    val cityId: String? = null,
    val categoryId: String? = null,
    val sort: PlaceSort = PlaceSort.TOP,
    val query: String = "",
    val places: List<Place> = emptyList(),
    val loading: Boolean = false,
    val metaLoaded: Boolean = false,
    val endReached: Boolean = false,
    @StringRes val error: Int? = null,
)

class DiscoverViewModel(private val repo: PlacesRepository) : ViewModel() {
    constructor() : this(PlacesRepository())

    private val _ui = MutableStateFlow(DiscoverUi())
    val ui: StateFlow<DiscoverUi> = _ui.asStateFlow()

    private var cursor: DocumentSnapshot? = null
    private var searchJob: Job? = null
    private var loadJob: Job? = null // stale responses (old city/category/query) must never be appended to the new list

    init { loadMeta() }

    fun loadMeta() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val cities = repo.cities()
                val categories = repo.categories()
                _ui.update { it.copy(cities = cities, categories = categories, cityId = it.cityId ?: cities.firstOrNull()?.id, metaLoaded = true) }
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun selectCity(id: String) { _ui.update { it.copy(cityId = id) }; refresh() }
    fun selectCategory(id: String?) { _ui.update { it.copy(categoryId = id) }; refresh() }
    fun selectSort(s: PlaceSort) { _ui.update { it.copy(sort = s) }; refresh() }

    fun setQuery(q: String) {
        _ui.update { it.copy(query = q) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch { delay(400); refresh() }
    }

    fun refresh() {
        loadJob?.cancel()
        cursor = null
        _ui.update { it.copy(places = emptyList(), endReached = false, loading = false) }
        loadMore()
    }

    fun loadMore() {
        val s = _ui.value
        if (s.loading || s.endReached) return
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                if (s.query.isNotBlank()) {
                    val found = repo.search(s.query)
                    _ui.update { it.copy(places = found, loading = false, endReached = true) }
                } else {
                    val city = s.cityId
                    if (city == null) {
                        _ui.update { it.copy(loading = false, endReached = true) }
                        return@launch
                    }
                    val page = repo.page(city, s.categoryId, s.sort, cursor)
                    cursor = page.cursor
                    _ui.update { it.copy(places = it.places + page.places, loading = false, endReached = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }
}
