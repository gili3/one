package app.jarrabt.user

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Event
import app.jarrabt.data.EventsRepository
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceFeedFilter
import app.jarrabt.data.PlaceFeedItem
import app.jarrabt.data.PlaceFeedRepository
import app.jarrabt.data.PlaceFeedSession
import app.jarrabt.data.forPhotoFeed
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.RatingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.jarrabt.data.zoneForCity
import java.util.TimeZone

/** One filter of the «التجارب» tab: what has been read so far and where it stands. */
data class FeedUi(
    val items: List<PlaceFeedItem> = emptyList(),
    val loading: Boolean = false,
    val end: Boolean = false,
    val error: Boolean = false,
    /** True once the first read finished (successfully), so an empty list means "nothing here" and not "not read yet". */
    val loaded: Boolean = false,
)

/** How many experiences the overview previews (edit.md §3.2 أ-4). */
const val PLACE_PREVIEW_COUNT = 3

data class PlaceDetailUi(
    val loading: Boolean = true,
    val place: Place? = null,
    val saved: Boolean = false,
    /** [saved] as read when the page loaded; the shown save count adds only the user's own change on top (see [shownSaveCount]). */
    val savedWhenLoaded: Boolean = false,
    val categoryName: String = "",
    /** edit.md §3.2 أ-4: the newest experiences (with a photo) for the overview; empty hides that section. */
    val preview: List<Experience> = emptyList(),
    /** edit.md §3.2 ب: the unified feed, one state per filter (الكل | صور | تقييمات). */
    val feeds: Map<PlaceFeedFilter, FeedUi> = emptyMap(),
    val mine: Experience? = null,
    /** S4: the user's own star rating of this place (1..5), saved at once and apart from any experience; null = not rated. */
    val myStars: Int? = null,
    val ratingSaving: Boolean = false,
    @StringRes val ratingError: Int? = null,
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
    private val feedRepo: PlaceFeedRepository = PlaceFeedRepository(),
    private val ratingsRepo: RatingsRepository = RatingsRepository(),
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
    private val feedJobs = HashMap<PlaceFeedFilter, Job>()
    private val sessions = HashMap<PlaceFeedFilter, PlaceFeedSession>()
    private var previewJob: Job? = null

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

    /** Reloads the overview preview and the feed from the top, and the user's own experience and stars (also after the form closes). */
    fun reloadExperiences() {
        // Reads still in flight belong to the old lists: cancel them so none can be appended to the fresh ones (U-10).
        feedJobs.values.forEach { it.cancel() }
        feedJobs.clear()
        sessions.clear()
        _ui.update { it.copy(feeds = emptyMap(), preview = emptyList()) }
        loadPreview()
        if (!isGuest) viewModelScope.launch {
            val mine = runCatching { expRepo.mine(placeId, uid) }.getOrNull()
            _ui.update { it.copy(mine = mine) }
        }
        if (!isGuest) viewModelScope.launch {
            // A failed read leaves what is shown (null on first load) instead of claiming "not rated".
            runCatching { ratingsRepo.mine(placeId, uid) }.onSuccess { stars -> _ui.update { it.copy(myStars = stars) } }
        }
    }

    /**
     * S4: saves the user's star rating at once (no text, no photo, no review). The stars show immediately; when the write fails
     * (rate limit, no network) they go back to what was stored and the error is shown. Tapping the stars already saved does nothing.
     */
    fun rate(stars: Int) {
        val s = _ui.value
        if (isGuest || s.ratingSaving || s.myStars == stars) return
        val before = s.myStars
        _ui.update { it.copy(myStars = stars, ratingSaving = true, ratingError = null) }
        viewModelScope.launch {
            try {
                ratingsRepo.save(uid, placeId, stars)
                _ui.update { it.copy(ratingSaving = false) }
                refreshPlaceQuietly()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.rate", e)
                _ui.update { it.copy(myStars = before, ratingSaving = false, ratingError = actionErrorFor(e)) }
            }
        }
    }

    /** S4: removes the user's rating (the stars empty out at once; they come back if the delete fails). */
    fun clearRating() {
        val s = _ui.value
        if (isGuest || s.ratingSaving || s.myStars == null) return
        val before = s.myStars
        _ui.update { it.copy(myStars = null, ratingSaving = true, ratingError = null) }
        viewModelScope.launch {
            try {
                ratingsRepo.delete(uid, placeId)
                _ui.update { it.copy(ratingSaving = false) }
                refreshPlaceQuietly()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.rate", e)
                _ui.update { it.copy(myStars = before, ratingSaving = false, ratingError = actionErrorFor(e)) }
            }
        }
    }

    /** The `onRatingWritten` function recomputes the place a moment after the write: re-read it (no spinner) to show the new average. */
    private fun refreshPlaceQuietly() {
        viewModelScope.launch {
            delay(2_000)
            runCatching { repo.place(placeId) }.getOrNull()?.let { fresh -> _ui.update { it.copy(place = fresh) } }
        }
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

    /** The newest approved experiences with a photo, three of them, for the overview (a few extra are read: blocked authors are removed on screen). */
    private fun loadPreview() {
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            try {
                val list = expRepo.latestForPlace(placeId, limit = (PLACE_PREVIEW_COUNT * 3).toLong()).forPhotoFeed()
                _ui.update { it.copy(preview = list) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.preview", e) // the section simply stays hidden; the feed tab has its own error and retry
            }
        }
    }

    /**
     * Reads the next batch of the feed for [filter] (edit.md §8, merged by the repository with stable cursors). Does nothing while a
     * read runs or after the end; after a failure it waits for [retryFeed] so a dead connection cannot loop.
     */
    fun loadFeed(filter: PlaceFeedFilter, manual: Boolean = false) {
        val cur = _ui.value.feeds[filter] ?: FeedUi()
        if (cur.loading || cur.end) return
        if (cur.error && !manual) return
        val session = sessions.getOrPut(filter) { PlaceFeedSession(placeId, filter) }
        setFeed(filter) { it.copy(loading = true, error = false) }
        feedJobs[filter] = viewModelScope.launch {
            try {
                val page = feedRepo.next(session)
                setFeed(filter) { f ->
                    val known = f.items.mapTo(HashSet()) { it.key }
                    f.copy(items = f.items + page.items.filter { it.key !in known }, loading = false, end = page.endReached, loaded = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorReason.record("place.feed", e)
                setFeed(filter) { it.copy(loading = false, error = true) }
            }
        }
    }

    fun retryFeed(filter: PlaceFeedFilter) = loadFeed(filter, manual = true)

    private fun setFeed(filter: PlaceFeedFilter, change: (FeedUi) -> FeedUi) =
        _ui.update { it.copy(feeds = it.feeds + (filter to change(it.feeds[filter] ?: FeedUi()))) }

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
