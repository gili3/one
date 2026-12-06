package app.jarrabt.admin

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.AdminEventsRepository
import app.jarrabt.data.Event
import app.jarrabt.data.EventDraft
import app.jarrabt.data.EventError
import app.jarrabt.data.EventsSource
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.Place
import app.jarrabt.data.Taxon
import app.jarrabt.data.validate
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.storage.StorageException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EventsUi(
    val events: List<Event> = emptyList(),
    val cities: List<Taxon> = emptyList(),
    val places: List<Place> = emptyList(),
    val loading: Boolean = false,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
    @StringRes val info: Int? = null,
)

@StringRes
internal fun eventErrorRes(e: EventError): Int = when (e) {
    EventError.TITLE -> R.string.ev_err_title
    EventError.DESCRIPTION -> R.string.ev_err_description
    EventError.CITY -> R.string.ev_err_city
    EventError.LOCATION -> R.string.ev_err_location
    EventError.START -> R.string.ev_err_start
    EventError.END_BEFORE_START -> R.string.ev_err_end_before_start
    EventError.STATUS -> R.string.err_save
    EventError.PUBLISH_AT -> R.string.ev_err_publish_at
}

class EventsViewModel(private val repo: EventsSource) : ViewModel() {
    constructor() : this(AdminEventsRepository())

    private val _ui = MutableStateFlow(EventsUi())
    val ui: StateFlow<EventsUi> = _ui.asStateFlow()

    private fun errorOf(e: Exception): Int {
        CrashReport.record("AdminEvents", e)
        return when {
            e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> R.string.err_no_permission
            e is StorageException && (e.errorCode == StorageException.ERROR_NOT_AUTHORIZED ||
                e.errorCode == StorageException.ERROR_NOT_AUTHENTICATED) -> R.string.ev_err_storage_denied
            e is StorageException -> R.string.err_storage_other
            else -> R.string.err_save
        }
    }

    fun clearMessages() { _ui.update { it.copy(error = null, info = null) } }

    /** Events are required; cities and linkable places are best effort (the form still works without them). */
    fun reload() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            try {
                val events = repo.events()
                val cities = runCatching { repo.cities() }.getOrDefault(emptyList())
                val places = runCatching { repo.places() }.getOrDefault(emptyList())
                _ui.update { it.copy(loading = false, events = events, cities = cities, places = places) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun save(context: Context, uid: String, draft: EventDraft, newCover: Uri?, onDone: () -> Unit) {
        draft.validate()?.let { problem -> _ui.update { it.copy(error = eventErrorRes(problem)) }; return }
        val appContext = context.applicationContext
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null) }
            try {
                val cover = withContext(Dispatchers.IO) { newCover?.let { ImageUtils.compress(appContext, it, maxSide = 1600) } }
                repo.save(uid, draft, cover)
                _ui.update { it.copy(busy = false, info = R.string.saved_ok) }
                reload()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = errorOf(e)) }
            }
        }
    }

    fun delete(event: Event, onDone: () -> Unit) {
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null) }
            try {
                repo.delete(event)
                _ui.update { it.copy(busy = false, info = R.string.ev_deleted) }
                reload()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = errorOf(e)) }
            }
        }
    }
}
