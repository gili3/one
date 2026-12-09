package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.zoneForCity
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.hasEnded
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.SearchFilters
import app.jarrabt.data.SearchHit
import app.jarrabt.data.SearchPlace
import app.jarrabt.data.SearchSort
import app.jarrabt.data.Taxon
import app.jarrabt.data.matchesQuery
import app.jarrabt.data.searchPlaceOf
import app.jarrabt.data.searchPlaces
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Places fetched per city for in-memory search (one Firestore read each). Beyond this, move to a server-side search engine. */
const val SEARCH_PLACES_CAP = 300L

/** Upcoming events fetched per city for the events chip and the "all" mix. */
const val SEARCH_EVENTS_CAP = 50L

/** A city's data older than this is reloaded when the tab is opened again. */
private const val STALE_AFTER_MS = 10 * 60 * 1000L

enum class SearchScope { PLACES, EVENTS }

data class SearchUi(
    val cities: List<Taxon> = emptyList(),
    val categories: List<Taxon> = emptyList(),
    val cityId: String? = null,
    val query: String = "",
    val scope: SearchScope = SearchScope.PLACES,
    val categoryId: String? = null,
    val openNow: Boolean = false,
    val sort: SearchSort = SearchSort.TOP,
    /** Places after query, category, open-now and sort. Empty in the events scope. */
    val hits: List<SearchHit> = emptyList(),
    /** Upcoming events matching the query: the whole result in the events scope, a trailing section in "all" while a query is typed. */
    val events: List<Event> = emptyList(),
    val metaLoaded: Boolean = false,
    val loading: Boolean = true,
    @StringRes val error: Int? = null,
    val eventsLoading: Boolean = false,
    val eventsFailed: Boolean = false,
    val hasLocation: Boolean = false,
    /** A location fix was requested by tapping "الأقرب" and has not come back yet. */
    val locating: Boolean = false,
    /** The last "الأقرب" attempt got no position (permission refused, location off, or error). */
    val locationFailed: Boolean = false,
) {
    val showsEventsSection: Boolean
        get() = scope == SearchScope.EVENTS || (categoryId == null && query.isNotBlank())
    val resultCount: Int get() = hits.size + events.size
    /** Filters that are on and live behind the filter button: «مفتوح الآن» and «الأقرب». */
    val activeFilterCount: Int
        get() = if (scope == SearchScope.PLACES) (if (openNow) 1 else 0) + (if (sort == SearchSort.NEAREST) 1 else 0) else 0
    val hasActiveFilters: Boolean
        get() = query.isNotBlank() || openNow || categoryId != null || scope != SearchScope.PLACES
}

class SearchViewModel(private val repo: PlacesRepository, private val eventsRepo: EventsRepository) : ViewModel() {
    constructor() : this(PlacesRepository(), EventsRepository())

    private val _ui = MutableStateFlow(SearchUi())
    val ui: StateFlow<SearchUi> = _ui.asStateFlow()

    private var places: List<SearchPlace> = emptyList()
    private var allEvents: List<Event> = emptyList()
    private var origin: Pair<Double, Double>? = null
    private var loadedAt = 0L
    private var cityJob: Job? = null // a late answer for a previous city must never replace the current one

    init { load() }

    /** Retry button: bypasses the shared cache so a failed or stale answer is not served again. */
    fun retry() { repo.invalidateCache(); load() }

    /** First load. */
    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val cities = repo.cities()
                val categories = repo.categories()
                _ui.update { it.copy(cities = cities, categories = categories, cityId = it.cityId ?: cities.firstOrNull()?.id, metaLoaded = true) }
                loadCity()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("search.meta", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    /** Places and events of the selected city. Each part fails on its own, so one error never hides the other. */
    private fun loadCity() {
        val city = _ui.value.cityId
        cityJob?.cancel()
        if (city == null) {
            places = emptyList(); allEvents = emptyList()
            _ui.update { it.copy(loading = false, eventsLoading = false, eventsFailed = false) }
            recompute()
            return
        }
        val categoryNames = _ui.value.categories.associate { it.id to it.name }
        cityJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, eventsLoading = true, eventsFailed = false) }
            launch {
                try {
                    val found = repo.mapPlaces(city, null, SEARCH_PLACES_CAP)
                    places = found.map { searchPlaceOf(it, categoryNames[it.categoryId].orEmpty()) }
                    loadedAt = System.currentTimeMillis()
                    _ui.update { it.copy(loading = false) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ErrorReason.record("search.city", e)
                    places = emptyList()
                    _ui.update { it.copy(loading = false, error = R.string.err_load) }
                }
                recompute()
            }
            launch { fetchEvents(city) }
        }
    }

    private suspend fun fetchEvents(city: String) {
        _ui.update { it.copy(eventsLoading = true, eventsFailed = false) }
        try {
            allEvents = eventsRepo.upcoming(city, limit = SEARCH_EVENTS_CAP, zone = zoneForCity(_ui.value.cities, city))
            _ui.update { it.copy(eventsLoading = false) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ErrorReason.record("search.events", e)
            allEvents = emptyList()
            _ui.update { it.copy(eventsLoading = false, eventsFailed = true) }
        }
        recompute()
    }

    /** Events only: the places already on screen are not read again. */
    fun retryEvents() {
        val city = _ui.value.cityId ?: return
        viewModelScope.launch { fetchEvents(city) }
    }

    /** Called when the tab is shown: data kept in memory is refreshed after a while. */
    fun refreshIfStale() {
        val s = _ui.value
        if (s.metaLoaded && !s.loading && System.currentTimeMillis() - loadedAt > STALE_AFTER_MS) loadCity()
    }

    /** Called every minute while the tab is visible: "open now" and the events' start filter move with the clock. */
    fun tick() = recompute()

    fun setQuery(q: String) { _ui.update { it.copy(query = q) }; recompute() }
    fun selectAll() { _ui.update { it.copy(scope = SearchScope.PLACES, categoryId = null) }; recompute() }
    fun selectEvents() { _ui.update { it.copy(scope = SearchScope.EVENTS, categoryId = null) }; recompute() }
    fun selectCategory(id: String) { _ui.update { it.copy(scope = SearchScope.PLACES, categoryId = id) }; recompute() }
    fun toggleOpenNow() { _ui.update { it.copy(openNow = !it.openNow) }; recompute() }
    fun selectCity(id: String) {
        if (id == _ui.value.cityId) return
        places = emptyList(); allEvents = emptyList() // never show the previous city's results under the new one
        _ui.update { it.copy(cityId = id) }
        recompute()
        loadCity()
    }

    /** "الأقرب" needs a position; with none known the screen asks for one and calls [setLocation] or [locationUnavailable]. */
    fun selectTopRated() { _ui.update { it.copy(sort = SearchSort.TOP, locating = false, locationFailed = false) }; recompute() }
    fun selectNearest() {
        if (origin != null) { _ui.update { it.copy(sort = SearchSort.NEAREST, locationFailed = false) }; recompute() }
        else _ui.update { it.copy(locating = true, locationFailed = false) }
    }

    fun setLocation(lat: Double, lng: Double) {
        origin = lat to lng
        _ui.update { it.copy(hasLocation = true, sort = if (it.locating) SearchSort.NEAREST else it.sort, locating = false, locationFailed = false) }
        recompute()
    }

    /** Only a user-requested attempt shows the message; the silent fetch on opening stays quiet. */
    fun locationUnavailable() {
        _ui.update { if (it.locating) it.copy(locating = false, locationFailed = true, sort = SearchSort.TOP) else it }
    }

    fun resetPlaceFilters() {
        _ui.update { it.copy(openNow = false, sort = SearchSort.TOP, locating = false, locationFailed = false) }
        recompute()
    }

    fun clearFilters() {
        _ui.update { it.copy(query = "", openNow = false, categoryId = null, scope = SearchScope.PLACES) }
        recompute()
    }

    private fun recompute() {
        val s = _ui.value
        val now = System.currentTimeMillis()
        val zone = zoneForCity(s.cities, s.cityId) // T30: «open now» and event ends follow the selected city's clock, not the phone's
        val hits = if (s.scope == SearchScope.EVENTS) emptyList() else
            searchPlaces(places, s.query, SearchFilters(s.categoryId, s.openNow, s.sort), origin, now, zone)
        // A running event stays listed until it ends (same rule as the home section).
        val events = if (s.showsEventsSection) allEvents.filter { !it.hasEnded(now, zone) && it.matchesQuery(s.query) } else emptyList()
        _ui.update { it.copy(hits = hits, events = events) }
    }
}
