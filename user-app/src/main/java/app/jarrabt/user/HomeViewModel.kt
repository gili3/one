package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.Geohash
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceSort
import app.jarrabt.data.PlacesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val HOME_NEARBY_RADIUS_M = 10_000.0

data class NearbyItem(val place: Place, val distanceM: Double)

data class HomeUi(
    val top: List<Place> = emptyList(),
    val categoryNames: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    /** null = location not known yet (permission not granted / not fetched). */
    val nearby: List<NearbyItem>? = null,
    val nearbyLoading: Boolean = false,
    val nearbyFailed: Boolean = false,
    /** Upcoming published events of the home city, soonest first. */
    val events: List<Event> = emptyList(),
    val eventsLoading: Boolean = true,
    val eventsFailed: Boolean = false,
)

class HomeViewModel(private val repo: PlacesRepository, private val eventsRepo: EventsRepository) : ViewModel() {
    constructor() : this(PlacesRepository(), EventsRepository())

    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()
    private var lastLocation: Pair<Double, Double>? = null
    private var cityId: String? = null

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false, eventsLoading = true, eventsFailed = false) }
            try {
                val categories = repo.categories()
                val city = repo.cities().firstOrNull()
                cityId = city?.id
                loadEvents()
                val top = if (city == null) emptyList() else repo.page(city.id, null, PlaceSort.TOP, null).places.take(5)
                _ui.update { it.copy(top = top, categoryNames = categories.associate { c -> c.id to c.name }, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // No city means events cannot load either; otherwise loadEvents() already owns that state.
                _ui.update { u ->
                    val base = u.copy(loading = false, failed = true)
                    if (cityId == null) base.copy(eventsLoading = false, eventsFailed = true) else base
                }
            }
        }
    }

    /** Own state and own retry: a failure here must not hide the places, and the other way round. */
    fun loadEvents() {
        val city = cityId
        viewModelScope.launch {
            if (city == null) { _ui.update { it.copy(events = emptyList(), eventsLoading = false, eventsFailed = false) }; return@launch }
            _ui.update { it.copy(eventsLoading = true, eventsFailed = false) }
            try {
                val upcoming = eventsRepo.upcoming(city)
                _ui.update { it.copy(events = upcoming, eventsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(eventsLoading = false, eventsFailed = true) }
            }
        }
    }

    /** Retry button: if the city itself never loaded, start over from the top. */
    fun retryEvents() { if (cityId == null) load() else loadEvents() }

    fun setLocation(lat: Double, lng: Double) {
        lastLocation = lat to lng
        loadNearby()
    }

    fun loadNearby() {
        val (lat, lng) = lastLocation ?: return
        viewModelScope.launch {
            _ui.update { it.copy(nearbyLoading = true, nearbyFailed = false) }
            try {
                val found = repo.nearby(lat, lng, HOME_NEARBY_RADIUS_M).take(10)
                    .map { NearbyItem(it, Geohash.distanceMeters(lat, lng, it.lat, it.lng)) }
                _ui.update { it.copy(nearby = found, nearbyLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(nearbyLoading = false, nearbyFailed = true) }
            }
        }
    }
}
