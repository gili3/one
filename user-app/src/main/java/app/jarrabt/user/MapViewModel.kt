package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.zoneForCity
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.SearchFilters
import app.jarrabt.data.SearchHit
import app.jarrabt.data.SearchPlace
import app.jarrabt.data.Taxon
import app.jarrabt.data.searchPlaceOf
import app.jarrabt.data.searchPlaces
import app.jarrabt.data.withCoordinates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** How many recent experiences the map card shows. */
const val LATEST_ON_MAP = 2L

/** Search radii for "experiences around here" (meters). */
val NEARBY_RADII = listOf(500, 1000, 3000)

data class MapUi(
    val cities: List<Taxon> = emptyList(),
    val categories: List<Taxon> = emptyList(),
    val cityId: String? = null,
    val categoryId: String? = null,
    val places: List<Place> = emptyList(),
    val selected: Place? = null,
    /** The two newest approved experiences of [selected], shown in the map card. */
    val selectedExperiences: List<Experience> = emptyList(),
    val nearbyRadius: Int? = null,
    val nearbyCenter: Pair<Double, Double>? = null,
    val nearby: List<Place> = emptyList(),
    val loading: Boolean = false,
    val metaLoaded: Boolean = false,
    @StringRes val error: Int? = null,
    /** The map's own search box; matches the city's places (name, category, address, description). */
    val query: String = "",
    val results: List<SearchHit> = emptyList(),
) {
    val searching: Boolean get() = query.isNotBlank()

    /**
     * What the map draws: search matches while a query is typed, nearby results while in nearby mode, otherwise
     * the city's places. Places without a location are never drawn (they would land at 0,0 in the ocean).
     */
    val visible: List<Place>
        get() = when {
            searching -> results.map { it.place }
            nearbyRadius != null -> nearby
            else -> places
        }.withCoordinates()
}

class MapViewModel(private val repo: PlacesRepository, private val expRepo: ExperiencesRepository) : ViewModel() {
    constructor() : this(PlacesRepository(), ExperiencesRepository())

    private val _ui = MutableStateFlow(MapUi())
    val ui: StateFlow<MapUi> = _ui.asStateFlow()

    /** The city's places prepared once for typing; rebuilt whenever the places or category names change. */
    private var candidates: List<SearchPlace> = emptyList()

    // Only the latest request of each kind may publish: an older answer (other city, other radius) is cancelled, never shown (U-08).
    private var loadJob: Job? = null
    private var placesJob: Job? = null
    private var nearbyJob: Job? = null

    /** The unfiltered nearby result, so a category change can re-filter it without a new query. */
    private var nearbyAll: List<Place> = emptyList()

    init { load() }

    /** Retry button: bypasses the shared cache. */
    fun retry() { repo.invalidateCache(); load() }

    fun load() {
        loadJob?.cancel()
        placesJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val cities = repo.cities()
                val categories = repo.categories()
                _ui.update { it.copy(cities = cities, categories = categories, cityId = it.cityId ?: cities.firstOrNull()?.id, metaLoaded = true) }
                reloadPlaces()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("map.meta", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun selectCity(id: String) {
        nearbyJob?.cancel()
        nearbyAll = emptyList()
        _ui.update { it.copy(cityId = id, selected = null, nearbyRadius = null, nearbyCenter = null, nearby = emptyList(), query = "", results = emptyList()) }
        launchReload()
    }

    fun selectCategory(id: String?) {
        // «Nearby» results are filtered by the new category too, not only the city's places.
        _ui.update { it.copy(categoryId = id, selected = null, nearby = nearbyAll.inCategory(id)) }
        launchReload()
    }

    private fun launchReload() {
        placesJob?.cancel()
        placesJob = viewModelScope.launch { reloadPlaces() }
    }

    /** Typing searches the loaded places; it leaves nearby mode so the two never fight over what the map shows. */
    fun setQuery(text: String) {
        _ui.update {
            if (text.isNotBlank()) it.copy(query = text, nearbyRadius = null, nearbyCenter = null, nearby = emptyList())
            else it.copy(query = text, results = emptyList())
        }
        recomputeResults()
    }

    private fun rebuildSearch() {
        val s = _ui.value
        val names = s.categories.associate { it.id to it.name }
        candidates = s.places.map { searchPlaceOf(it, names[it.categoryId].orEmpty()) }
        recomputeResults()
    }

    private fun recomputeResults() {
        val q = _ui.value.query
        if (q.isBlank()) return
        val hits = searchPlaces(candidates, q, SearchFilters(), origin = null, nowMillis = System.currentTimeMillis(), zone = zoneForCity(_ui.value.cities, _ui.value.cityId))
        _ui.update { if (it.query == q) it.copy(results = hits) else it }
    }
    fun select(place: Place?) {
        _ui.update { it.copy(selected = place, selectedExperiences = emptyList()) }
        if (place == null || place.ratingCount == 0L) return
        viewModelScope.launch {
            val latest = runCatching { expRepo.latestForPlace(place.id, LATEST_ON_MAP) }.getOrDefault(emptyList())
            // Ignore the answer if the user already picked another place.
            _ui.update { if (it.selected?.id == place.id) it.copy(selectedExperiences = latest) else it }
        }
    }

    private suspend fun reloadPlaces() {
        val s = _ui.value
        val city = s.cityId
        if (city == null) { _ui.update { it.copy(loading = false, places = emptyList()) }; return }
        _ui.update { it.copy(loading = true, error = null) }
        try {
            val list = repo.mapPlaces(city, s.categoryId)
            _ui.update { it.copy(places = list, loading = false) }
            rebuildSearch()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorReason.record("map.places", e)
            _ui.update { it.copy(loading = false, error = R.string.err_load) }
        }
    }

    /** Turn nearby mode on around a point (user location or map center). */
    fun showNearby(lat: Double, lng: Double, radiusM: Int) {
        nearbyJob?.cancel()
        nearbyJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, selected = null, nearbyRadius = radiusM, nearbyCenter = lat to lng) }
            try {
                nearbyAll = repo.nearby(lat, lng, radiusM.toDouble())
                _ui.update { it.copy(nearby = nearbyAll.inCategory(it.categoryId), loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("map.nearby", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun clearNearby() {
        nearbyJob?.cancel()
        nearbyAll = emptyList()
        _ui.update { it.copy(nearbyRadius = null, nearbyCenter = null, nearby = emptyList(), loading = false) }
    }
}

/** Places of one category, or all of them when [categoryId] is null. */
internal fun List<Place>.inCategory(categoryId: String?): List<Place> =
    if (categoryId == null) this else filter { it.categoryId == categoryId }
