package app.jarrabt.user

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.SavedRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.zoneForCity
import java.util.TimeZone

/** [event] == null with no failure means "not available": deleted, cancelled or not published (the rules hide those). */
data class EventDetailUi(
    val loading: Boolean = true,
    val event: Event? = null,
    val failed: Boolean = false,
    /** The signed-in user saved this event (design page 6 «فعاليات»). */
    val saved: Boolean = false,
    val savingBusy: Boolean = false,
    /** T28-2 «مهتم»: this user marked interest, and the state at load (to adjust the server count without a reload). */
    val interested: Boolean = false,
    val interestedAtLoad: Boolean = false,
    val interestBusy: Boolean = false,
    val interestFailed: Boolean = false,
    /** Saving/unsaving failed; the screen shows a short message. */
    val saveFailed: Boolean = false,
    /** The event's city zone (T30): its start and end are shown on that clock, not the phone's. */
    val zone: TimeZone = TimeZone.getDefault(),
    /** T28-5: approved attendee experiences; a failed read just leaves the list empty (the event itself still shows). */
    val attendeeExperiences: List<Experience> = emptyList(),
)

/** [uid] is blank for guests: they cannot save, so no saved state is read. */
class EventDetailViewModel(
    private val id: String,
    private val uid: String,
    private val repo: EventsRepository,
    private val saved: SavedRepository,
    private val places: PlacesRepository = PlacesRepository(),
    private val experiences: ExperiencesRepository = ExperiencesRepository(),
) : ViewModel() {
    constructor(id: String, uid: String) : this(id, uid, EventsRepository(), SavedRepository())

    private val _ui = MutableStateFlow(EventDetailUi())
    val ui: StateFlow<EventDetailUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, failed = false) }
            try {
                val event = repo.event(id)
                // A failed saved-state read must not hide the event itself: treat it as "not saved".
                val isSaved = event != null && uid.isNotBlank() && runCatching { saved.isEventSaved(uid, id) }.getOrDefault(false)
                val zone = event?.let { e -> zoneForCity(runCatching { places.cities() }.getOrDefault(emptyList()), e.cityId) } ?: TimeZone.getDefault()
                val isInterested = event != null && uid.isNotBlank() && runCatching { saved.isEventInterested(uid, id) }.getOrDefault(false)
                val attendees = if (event != null && event.placeId.isNotBlank()) runCatching { experiences.forEvent(id) }.getOrDefault(emptyList()) else emptyList()
                _ui.update { it.copy(loading = false, event = event, saved = isSaved, interested = isInterested, interestedAtLoad = isInterested, zone = zone, attendeeExperiences = attendees) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("event.load", e)
                _ui.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    /** The view model outlives the screen, and the event may have been un/saved from the favourites page meanwhile. */
    fun refreshSaved() {
        if (uid.isBlank() || _ui.value.event == null) return
        viewModelScope.launch {
            runCatching { saved.isEventSaved(uid, id) }.onSuccess { v -> _ui.update { it.copy(saved = v) } }
        }
    }

    /** Marks or clears interest; the button flips only after Firestore accepted the write. */
    fun toggleInterested() {
        val s = _ui.value
        if (uid.isBlank() || s.event == null || s.interestBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(interestBusy = true, interestFailed = false) }
            try {
                saved.setEventInterested(uid, id, !s.interested)
                _ui.update { it.copy(interested = !s.interested, interestBusy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(interestBusy = false, interestFailed = true) }
            }
        }
    }

    /** Saves or unsaves the event; the button flips only after Firestore accepted the write. */
    fun toggleSaved() {
        val s = _ui.value
        if (uid.isBlank() || s.event == null || s.savingBusy) return
        viewModelScope.launch {
            _ui.update { it.copy(savingBusy = true, saveFailed = false) }
            try {
                saved.setEventSaved(uid, id, !s.saved)
                _ui.update { it.copy(saved = !s.saved, savingBusy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(savingBusy = false, saveFailed = true) }
            }
        }
    }
}
