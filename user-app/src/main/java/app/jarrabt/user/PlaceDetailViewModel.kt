package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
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
import app.jarrabt.data.zoneForCity
import java.util.TimeZone

data class PlaceDetailUi(
    val loading: Boolean = true,
    val place: Place? = null,
    val saved: Boolean = false,
    /** [saved] as read when the page loaded; the shown save count adds only the user's own change on top (see [shownSaveCount]). */
    val savedWhenLoaded: Boolean = false,
    val categoryName: String = "",
    val experiences: List<Experience> = emptyList(),
    val mine: Experience? = null,
    val expLoading: Boolean = false,
    val expEnd: Boolean = false,
    val expError: Boolean = false,
    /** True from the moment the inline composer sent an experience until the user's own experience has been re-read. */
    val justSent: Boolean = false,
    /** The place's city zone (T30): «open now» and event times are shown on that clock, not the phone's. */
    val zone: TimeZone = TimeZone.getDefault(),
    val events: List<Event> = emptyList(),
    val eventsLoading: Boolean = false,
    val eventsLoaded: Boolean = false,
    val eventsError: Boolean = false,
    @StringRes val error: Int? = null,
)

class PlaceDetailViewModel(
    private val placeId: String,
    private val uid: String,
    private val isGuest: Boolean,
    private val repo: PlacesRepository = PlacesRepository(),
    private val expRepo: ExperiencesRepository = ExperiencesRepository(),
    private val eventsRepo: EventsRepository = EventsRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(PlaceDetailUi())
    val ui: StateFlow<PlaceDetailUi> = _ui.asStateFlow()

    init { load() }

    /**
     * The view model outlives the screen, so the place may have been un/saved from the favourites page meanwhile:
     * when the stored state differs from what is shown, reload (which also refreshes the save count).
     */
    fun refreshSaved() {
        val s = _ui.value
        if (isGuest || s.place == null || s.loading) return
        viewModelScope.launch {
            val now = runCatching { repo.isSaved(uid, placeId) }.getOrNull() ?: return@launch
            if (now != _ui.value.saved) load()
        }
    }

    private var loadJob: Job? = null
    private var expJob: Job? = null

    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val place = repo.place(placeId)
                val saved = if (!isGuest && place != null) runCatching { repo.isSaved(uid, placeId) }.getOrDefault(false) else false
                val categoryName = place?.let { p -> runCatching { repo.categories() }.getOrDefault(emptyList()).firstOrNull { it.id == p.categoryId }?.name }.orEmpty()
                val zone = place?.let { p -> zoneForCity(runCatching { repo.cities() }.getOrDefault(emptyList()), p.cityId) } ?: TimeZone.getDefault()
                _ui.update { it.copy(loading = false, place = place, saved = saved, savedWhenLoaded = saved, categoryName = categoryName, zone = zone, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.load", e)
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    private var expCursor: DocumentSnapshot? = null

    /** Reloads the first page of approved experiences and the user's own one (also after the form closes). */
    fun reloadExperiences() {
        // A page still in flight belongs to the old list: cancel it so it can neither block this reload nor be appended (U-10).
        expJob?.cancel()
        expCursor = null
        _ui.update { it.copy(experiences = emptyList(), expEnd = false, expLoading = false, expError = false) }
        loadMoreExperiences()
        if (!isGuest) viewModelScope.launch {
            val mine = runCatching { expRepo.mine(placeId, uid) }.getOrNull()
            _ui.update { it.copy(mine = mine, justSent = false) }
        }
    }

    /** The inline composer sent an experience: hide it right away and re-read the user's own (now pending) one. */
    fun onExperienceSent() {
        _ui.update { it.copy(justSent = true) }
        reloadExperiences()
    }

    /** Upcoming published events at this place; loaded once when the activity tab is first opened. */
    fun loadEvents() {
        val s = _ui.value
        if (s.eventsLoading || s.eventsLoaded) return
        viewModelScope.launch {
            _ui.update { it.copy(eventsLoading = true, eventsError = false) }
            try {
                val events = eventsRepo.forPlace(placeId, zone = _ui.value.zone)
                _ui.update { it.copy(events = events, eventsLoading = false, eventsLoaded = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.events", e)
                _ui.update { it.copy(eventsLoading = false, eventsError = true) }
            }
        }
    }

    fun retryEvents() {
        _ui.update { it.copy(eventsLoaded = false) }
        loadEvents()
    }

    fun loadMoreExperiences() {
        val s = _ui.value
        if (s.expLoading || s.expEnd) return
        expJob = viewModelScope.launch {
            _ui.update { it.copy(expLoading = true, expError = false) }
            try {
                val page = expRepo.forPlace(placeId, expCursor)
                expCursor = page.cursor
                _ui.update { it.copy(experiences = it.experiences + page.items, expLoading = false, expEnd = page.endReached) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.experiences", e)
                _ui.update { it.copy(expLoading = false, expError = true) }
            }
        }
    }

    fun toggleSaved() {
        if (isGuest) { _ui.update { it.copy(error = R.string.guest_cant_save) }; return }
        val target = !_ui.value.saved
        viewModelScope.launch {
            try {
                repo.setSaved(uid, placeId, target)
                _ui.update { it.copy(saved = target, error = null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(error = R.string.verify_to_save) }
            }
        }
    }
}
