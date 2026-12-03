package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.Geohash
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceSort
import app.jarrabt.data.PlacesRepository
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

const val HOME_NEARBY_RADIUS_M = 10_000.0

/** Upcoming events read for the home list (one query); beyond this the Search tab's events chip covers the rest. */
const val HOME_EVENTS_CAP = 50L

data class NearbyItem(val place: Place, val distanceM: Double)

data class HomeUi(
    val top: List<Place> = emptyList(),
    val categoryNames: Map<String, String> = emptyMap(),
    val loading: Boolean = true,
    val failed: Boolean = false,
    /** Next page of the top-rated list is being fetched. */
    val loadingMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    /** True once the last page of top-rated places has been read. */
    val topEndReached: Boolean = false,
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
    private var topCursor: DocumentSnapshot? = null
    private var moreJob: Job? = null // a late page of an older load must never be appended to a fresh list

    init { load() }

    fun load() {
        moreJob?.cancel()
        topCursor = null
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false, loadingMore = false, loadMoreFailed = false, topEndReached = false, eventsLoading = true, eventsFailed = false) }
            try {
                val categories = repo.categories()
                val city = repo.cities().firstOrNull()
                cityId = city?.id
                loadEvents()
                val first = city?.let { repo.page(it.id, null, PlaceSort.TOP, null) }
                topCursor = first?.cursor
                _ui.update {
                    it.copy(
                        top = first?.places.orEmpty(), categoryNames = categories.associate { c -> c.id to c.name },
                        loading = false, topEndReached = first?.endReached ?: true,
                    )
                }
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

    /**
     * Next page of the top-rated list, called when the list scrolls near its end. After a failure it stops on its own
     * (otherwise a dead connection would retry in a loop) and waits for the retry button, which passes [manual].
     */
    fun loadMore(manual: Boolean = false) {
        val s = _ui.value
        val city = cityId ?: return
        if (s.loading || s.failed || s.loadingMore || s.topEndReached) return
        if (s.loadMoreFailed && !manual) return
        moreJob = viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, loadMoreFailed = false) }
            try {
                val page = repo.page(city, null, PlaceSort.TOP, topCursor)
                topCursor = page.cursor ?: topCursor
                _ui.update { u ->
                    val known = u.top.mapTo(HashSet<String>()) { p -> p.id }
                    u.copy(top = u.top + page.places.filter { p -> p.id !in known }, loadingMore = false, topEndReached = page.endReached)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loadingMore = false, loadMoreFailed = true) }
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
                val upcoming = eventsRepo.upcoming(city, limit = HOME_EVENTS_CAP)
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
                val found = repo.nearby(lat, lng, HOME_NEARBY_RADIUS_M)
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
