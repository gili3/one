package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.zoneForCity
import app.jarrabt.data.Event
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.Geohash
import app.jarrabt.data.Place
import app.jarrabt.data.HOME_STRIP_SIZE
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.Taxon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val HOME_NEARBY_RADIUS_M = 10_000.0

/** Upcoming events read for the home list (one query); beyond this the Search tab's events chip covers the rest. */
const val HOME_EVENTS_CAP = 50L

/** Places read per strip on the home screen (the strips show [HOME_STRIP_SIZE]); the full lists read more. */
private const val HOME_READ_LIMIT = 40L

data class NearbyItem(val place: Place, val distanceM: Double)

data class HomeUi(
    /** Active cities; the chips row shows only when there is more than one (U-05). */
    val cities: List<Taxon> = emptyList(),
    val cityId: String? = null,
    /** edit.md §2.2: rated places only, best first (Bayesian); empty hides the section. */
    val top: List<Place> = emptyList(),
    /** edit.md §2.3: places with no ratings yet, newest first; empty hides the section. */
    val newPlaces: List<Place> = emptyList(),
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
    /** Batch 5: newest approved experiences across the app (own state and own retry). Blocked authors are filtered on screen. */
    val latest: List<Experience> = emptyList(),
    val latestLoading: Boolean = true,
    val latestFailed: Boolean = false,
)

class HomeViewModel(
    private val repo: PlacesRepository,
    private val eventsRepo: EventsRepository,
    private val experiencesRepo: ExperiencesRepository? = null,
) : ViewModel() {
    constructor() : this(PlacesRepository(), EventsRepository(), ExperiencesRepository())

    private val _ui = MutableStateFlow(HomeUi())
    val ui: StateFlow<HomeUi> = _ui.asStateFlow()
    private var lastLocation: Pair<Double, Double>? = null
    private var cityId: String? = null
    private var chosenCityId: String? = null // the user's pick survives reloads; null = first city
    private var loadJob: Job? = null // switching city quickly: only the latest load may write
    private var eventsJob: Job? = null
    private var latestJob: Job? = null

    init { load() }

    /** Retry button: bypasses the shared cache. */
    fun retry() { repo.invalidateCache(); load() }

    fun selectCity(id: String) {
        if (id == cityId) return
        chosenCityId = id
        load()
    }

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false, eventsLoading = true, eventsFailed = false) }
            try {
                val categories = repo.categories()
                val cities = repo.cities()
                val city = cities.firstOrNull { it.id == chosenCityId } ?: cities.firstOrNull()
                cityId = city?.id
                // The nearby list is city-independent (distance), so only the city's lists restart.
                _ui.update { it.copy(cities = cities, cityId = city?.id, top = emptyList(), newPlaces = emptyList(), events = emptyList()) }
                loadEvents()
                loadLatest()
                // Both place strips are read together; each reads only the strip's share of the city's places.
                val (top, fresh) = if (city == null) emptyList<Place>() to emptyList() else coroutineScope {
                    val t = async { repo.topRated(city.id, HOME_READ_LIMIT) }
                    val n = async { repo.newPlaces(city.id, HOME_READ_LIMIT) }
                    t.await() to n.await()
                }
                _ui.update {
                    it.copy(
                        top = top.take(HOME_STRIP_SIZE), newPlaces = fresh.take(HOME_STRIP_SIZE),
                        categoryNames = categories.associate { c -> c.id to c.name }, loading = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("home.load", e)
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
        eventsJob?.cancel()
        eventsJob = viewModelScope.launch {
            if (city == null) { _ui.update { it.copy(events = emptyList(), eventsLoading = false, eventsFailed = false) }; return@launch }
            _ui.update { it.copy(eventsLoading = true, eventsFailed = false) }
            try {
                val upcoming = eventsRepo.upcoming(city, limit = HOME_EVENTS_CAP, zone = zoneForCity(_ui.value.cities, city))
                _ui.update { it.copy(events = upcoming, eventsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("home.events", e)
                _ui.update { it.copy(eventsLoading = false, eventsFailed = true) }
            }
        }
    }

    /** Newest experiences for the home strip; one page, failing on its own without touching the places or events. */
    fun loadLatest() {
        val r = experiencesRepo ?: run { _ui.update { it.copy(latestLoading = false) }; return }
        latestJob?.cancel()
        latestJob = viewModelScope.launch {
            _ui.update { it.copy(latestLoading = true, latestFailed = false) }
            try {
                val page = r.feed(top = false, cursor = null)
                _ui.update { it.copy(latest = page.items, latestLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("home.latest", e)
                _ui.update { it.copy(latestLoading = false, latestFailed = true) }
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
                val found = repo.nearby(lat, lng, HOME_NEARBY_RADIUS_M)
                    .map { NearbyItem(it, Geohash.distanceMeters(lat, lng, it.lat, it.lng)) }
                _ui.update { it.copy(nearby = found, nearbyLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("home.nearby", e)
                _ui.update { it.copy(nearbyLoading = false, nearbyFailed = true) }
            }
        }
    }
}
