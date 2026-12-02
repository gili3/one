package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.Taxon
import kotlinx.coroutines.CancellationException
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
) {
    /** What the map draws: nearby results while in nearby mode, otherwise the city's places. */
    val visible: List<Place> get() = if (nearbyRadius != null) nearby else places
}

class MapViewModel(private val repo: PlacesRepository, private val expRepo: ExperiencesRepository) : ViewModel() {
    constructor() : this(PlacesRepository(), ExperiencesRepository())

    private val _ui = MutableStateFlow(MapUi())
    val ui: StateFlow<MapUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val cities = repo.cities()
                val categories = repo.categories()
                _ui.update { it.copy(cities = cities, categories = categories, cityId = it.cityId ?: cities.firstOrNull()?.id, metaLoaded = true) }
                reloadPlaces()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun selectCity(id: String) { _ui.update { it.copy(cityId = id, selected = null, nearbyRadius = null) }; viewModelScope.launch { reloadPlaces() } }
    fun selectCategory(id: String?) { _ui.update { it.copy(categoryId = id, selected = null) }; viewModelScope.launch { reloadPlaces() } }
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
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _ui.update { it.copy(loading = false, error = R.string.err_load) }
        }
    }

    /** Turn nearby mode on around a point (user location or map center). */
    fun showNearby(lat: Double, lng: Double, radiusM: Int) {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, selected = null, nearbyRadius = radiusM, nearbyCenter = lat to lng) }
            try {
                val found = repo.nearby(lat, lng, radiusM.toDouble())
                    .filter { p -> _ui.value.categoryId == null || p.categoryId == _ui.value.categoryId }
                _ui.update { it.copy(nearby = found, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun clearNearby() { _ui.update { it.copy(nearbyRadius = null, nearbyCenter = null, nearby = emptyList()) } }
}
