package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.GroupCard
import app.jarrabt.data.GroupNameIssue
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceGroup
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.SavedPlaceRef
import app.jarrabt.data.SavedRepository
import app.jarrabt.data.SavedSort
import app.jarrabt.data.SearchHit
import app.jarrabt.data.groupCards
import app.jarrabt.data.groupNameIssue
import app.jarrabt.data.mergeSavedRefs
import app.jarrabt.data.resolveSavedPlaces
import app.jarrabt.data.orderSavedEvents
import app.jarrabt.data.savedHits
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.jarrabt.data.Taxon
import app.jarrabt.data.zoneForCity

enum class SavedTab { PLACES, EVENTS, GROUPS }

data class SavedUi(
    val tab: SavedTab = SavedTab.PLACES,
    val loading: Boolean = true,
    @StringRes val error: Int? = null,
    val refs: List<SavedPlaceRef> = emptyList(),
    val places: Map<String, Place> = emptyMap(),
    val categoryNames: Map<String, String> = emptyMap(),
    /** Active cities, for each saved place's and event's own zone (T30); a city missing here uses the phone's zone. */
    val cities: List<Taxon> = emptyList(),
    val groups: List<PlaceGroup> = emptyList(),
    /** When set, the places tab shows only this group's places. */
    val groupFilter: String? = null,
    val sort: SavedSort = SavedSort.RECENT,
    val origin: Pair<Double, Double>? = null,
    /** A position was requested by tapping «الأقرب» and has not come back yet. */
    val locating: Boolean = false,
    val locationFailed: Boolean = false,
    val hits: List<SearchHit> = emptyList(),
    val groupCards: List<GroupCard> = emptyList(),
    val events: List<Event> = emptyList(),
    val eventsLoading: Boolean = false,
    val eventsFailed: Boolean = false,
    /** A write (unsave, group change…) is running; further writes wait. */
    val busy: Boolean = false,
    /** More saved places exist beyond those loaded (shown as «عرض المزيد»), and the next page is being fetched. */
    val hasMoreRefs: Boolean = false,
    val loadingMore: Boolean = false,
    /** One-off message after an action (invalid group name, failed write); cleared by the screen once shown. */
    @StringRes val notice: Int? = null,
) {
    val activeGroup: PlaceGroup? get() = groups.firstOrNull { it.id == groupFilter }
}

@StringRes
private fun GroupNameIssue.message(): Int = when (this) {
    GroupNameIssue.EMPTY -> R.string.sav_name_empty
    GroupNameIssue.TOO_LONG -> R.string.sav_name_long
    GroupNameIssue.DUPLICATE -> R.string.sav_name_taken
    GroupNameIssue.LIMIT -> R.string.sav_groups_limit
}

/**
 * Design page 6 «المفضلة»: saved places, saved events and the user's private groups, all from `users/{uid}/…` in Firestore.
 * Loaded again on every visit of the tab; writes update the screen locally only after Firestore accepted them.
 */
class SavedViewModel(
    private val uid: String,
    private val saved: SavedRepository = SavedRepository(),
    private val places: PlacesRepository = PlacesRepository(),
    private val events: EventsRepository = EventsRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(SavedUi())
    val ui: StateFlow<SavedUi> = _ui.asStateFlow()

    private var refsCursor: com.google.firebase.firestore.DocumentSnapshot? = null

    // The screen calls load() on every visit (including the first), so there is no init-time load.
    fun load() {
        viewModelScope.launch {
            // Visiting again keeps the old list on screen while it refreshes.
            _ui.update { it.copy(loading = it.refs.isEmpty() && it.groups.isEmpty(), error = null) }
            try {
                coroutineScope {
                    val refsD = async { saved.savedPlaceRefsPage(uid, null) }
                    val groupsD = async { saved.groups(uid) }
                    val catsD = async { runCatching { places.categories() }.getOrDefault(emptyList()) }
                    val citiesD = async { runCatching { places.cities() }.getOrDefault(emptyList()) }
                    val page = refsD.await()
                    val refs = page.refs
                    refsCursor = page.cursor
                    val lookup = saved.placesByIds(refs.map { it.placeId })
                    val groups = groupsD.await()
                    val cats = catsD.await().associate { it.id to it.name }
                    val cities = citiesD.await()
                    _ui.update { s ->
                        val filter = s.groupFilter?.takeIf { f -> groups.any { it.id == f } }
                        val resolved = resolveSavedPlaces(lookup, s.places)
                        recompute(
                            s.copy(
                                refs = refs, places = resolved.places, hasMoreRefs = !page.endReached, groups = groups, categoryNames = cats, cities = cities, groupFilter = filter, loading = false,
                                error = if (resolved.incomplete) R.string.err_load else null,
                            ),
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("saved.load", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
        loadEvents()
    }

    /** Fetches the next page of saved places and adds it to the list; a failure keeps what is shown and offers the button again. */
    fun loadMore() {
        val s0 = _ui.value
        if (!s0.hasMoreRefs || s0.loadingMore || s0.loading) return
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true) }
            try {
                val page = saved.savedPlaceRefsPage(uid, refsCursor)
                val lookup = saved.placesByIds(page.refs.map { it.placeId })
                refsCursor = page.cursor ?: refsCursor
                _ui.update { s ->
                    val resolved = resolveSavedPlaces(lookup, s.places)
                    recompute(s.copy(refs = mergeSavedRefs(s.refs, page.refs), places = s.places + resolved.places, hasMoreRefs = !page.endReached, loadingMore = false))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loadingMore = false, notice = R.string.err_action) }
            }
        }
    }

    fun loadEvents() {
        viewModelScope.launch {
            _ui.update { it.copy(eventsLoading = true, eventsFailed = false) }
            try {
                val refs = saved.savedEventRefs(uid)
                // Unpublished / deleted events are not readable (rules) and simply do not show.
                val list = coroutineScope { refs.map { r -> async { events.event(r.eventId) } }.awaitAll() }.filterNotNull()
                _ui.update { it.copy(events = orderSavedEvents(list, System.currentTimeMillis()), eventsLoading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("saved.events", e)
                _ui.update { it.copy(eventsLoading = false, eventsFailed = true) }
            }
        }
    }

    // ---------------- navigation inside the page ----------------

    fun selectTab(tab: SavedTab) = _ui.update { it.copy(tab = tab) }

    /** Opens a group: the places tab filtered to its places. */
    fun openGroup(id: String) = _ui.update { recompute(it.copy(tab = SavedTab.PLACES, groupFilter = id)) }
    fun clearGroup() = _ui.update { recompute(it.copy(groupFilter = null)) }

    fun selectRecent() = _ui.update { recompute(it.copy(sort = SavedSort.RECENT, locating = false, locationFailed = false)) }

    /** «الأقرب» needs a position; with none known the screen asks for one and calls [setLocation] or [locationUnavailable]. */
    fun selectNearest() {
        if (_ui.value.origin != null) _ui.update { recompute(it.copy(sort = SavedSort.NEAREST, locationFailed = false)) }
        else _ui.update { it.copy(locating = true, locationFailed = false) }
    }

    fun setLocation(lat: Double, lng: Double) = _ui.update {
        recompute(it.copy(origin = lat to lng, sort = if (it.locating) SavedSort.NEAREST else it.sort, locating = false, locationFailed = false))
    }

    fun locationUnavailable() = _ui.update {
        if (it.locating) recompute(it.copy(locating = false, locationFailed = true, sort = SavedSort.RECENT)) else it
    }

    fun consumeNotice() = _ui.update { it.copy(notice = null) }

    // ---------------- writes ----------------

    private fun write(block: suspend () -> Unit) {
        if (_ui.value.busy) return
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, notice = null) }
            try {
                block()
                _ui.update { it.copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, notice = R.string.err_action) }
            }
        }
    }

    fun unsavePlace(placeId: String) = write {
        saved.unsavePlace(uid, placeId)
        _ui.update { s -> recompute(s.copy(refs = s.refs.filterNot { it.placeId == placeId })) }
    }

    fun unsaveEvent(eventId: String) = write {
        saved.setEventSaved(uid, eventId, false)
        _ui.update { s -> s.copy(events = s.events.filterNot { it.id == eventId }) }
    }

    /** Creates a group; with [thenAddPlaceId] the saved place is put into it straight away (from the group picker). */
    fun createGroup(name: String, thenAddPlaceId: String? = null) {
        val issue = groupNameIssue(name, _ui.value.groups)
        if (issue != null) { _ui.update { it.copy(notice = issue.message()) }; return }
        write {
            val id = saved.createGroup(uid, name)
            val group = PlaceGroup(id, name.trim(), System.currentTimeMillis())
            _ui.update { s -> recompute(s.copy(groups = s.groups + group)) }
            if (thenAddPlaceId != null) {
                val current = _ui.value.refs.firstOrNull { it.placeId == thenAddPlaceId }?.groupIds.orEmpty()
                saved.setPlaceGroups(uid, thenAddPlaceId, current + id)
                _ui.update { s -> recompute(s.copy(refs = s.refs.map { if (it.placeId == thenAddPlaceId) it.copy(groupIds = current + id) else it })) }
            }
        }
    }

    fun renameGroup(id: String, name: String) {
        val issue = groupNameIssue(name, _ui.value.groups, ignoreId = id)
        if (issue != null) { _ui.update { it.copy(notice = issue.message()) }; return }
        write {
            saved.renameGroup(uid, id, name)
            _ui.update { s -> recompute(s.copy(groups = s.groups.map { if (it.id == id) it.copy(name = name.trim()) else it })) }
        }
    }

    /** Deletes the group only; its places stay in the favourites. */
    fun deleteGroup(id: String) = write {
        val members = _ui.value.refs.filter { id in it.groupIds }.map { it.placeId }
        saved.deleteGroup(uid, id, members)
        _ui.update { s ->
            recompute(
                s.copy(
                    groups = s.groups.filterNot { it.id == id },
                    refs = s.refs.map { if (id in it.groupIds) it.copy(groupIds = it.groupIds - id) else it },
                    groupFilter = s.groupFilter?.takeIf { it != id },
                ),
            )
        }
    }

    fun setPlaceGroups(placeId: String, groupIds: List<String>) = write {
        saved.setPlaceGroups(uid, placeId, groupIds)
        _ui.update { s -> recompute(s.copy(refs = s.refs.map { if (it.placeId == placeId) it.copy(groupIds = groupIds) else it })) }
    }

    /** Derives the list rows and group cards from the raw state. Pure: same inputs, same output. */
    private fun recompute(s: SavedUi): SavedUi = s.copy(
        hits = savedHits(s.refs, s.places, s.categoryNames, s.groupFilter, s.sort, s.origin, System.currentTimeMillis()) { p -> zoneForCity(s.cities, p.cityId) },
        groupCards = groupCards(s.groups, s.refs, s.places),
    )
}
