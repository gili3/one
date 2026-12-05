package app.jarrabt.admin

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.AdminRepository
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceDraft
import app.jarrabt.data.PlaceConflictException
import app.jarrabt.data.PlaceImages
import app.jarrabt.data.mergePage
import app.jarrabt.data.Taxon
import com.google.firebase.firestore.DocumentSnapshot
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

data class AdminUi(
    val places: List<Place> = emptyList(),
    val categories: List<Taxon> = emptyList(),
    val cities: List<Taxon> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    /** True once the last page of places was loaded. */
    val placesEnd: Boolean = true,
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
    @StringRes val info: Int? = null,
)

class AdminViewModel(private val repo: AdminRepository) : ViewModel() {
    constructor() : this(AdminRepository())

    private val _ui = MutableStateFlow(AdminUi())
    val ui: StateFlow<AdminUi> = _ui.asStateFlow()
    private var placesCursor: DocumentSnapshot? = null
    private var generation = 0 // a late answer of an older reload is dropped

    init { reload() }

    private fun errorOf(e: Exception): Int {
        CrashReport.record("AdminSave", e)
        return when {
            e is PlaceConflictException -> R.string.err_place_changed
            e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> R.string.err_no_permission
            e is StorageException && (e.errorCode == StorageException.ERROR_NOT_AUTHORIZED ||
                e.errorCode == StorageException.ERROR_NOT_AUTHENTICATED) -> R.string.err_storage_denied
            e is StorageException && (e.errorCode == StorageException.ERROR_BUCKET_NOT_FOUND ||
                e.errorCode == StorageException.ERROR_PROJECT_NOT_FOUND) -> R.string.err_storage_setup
            e is StorageException -> R.string.err_storage_other
            else -> R.string.err_save
        }
    }

    fun reload() {
        val gen = ++generation
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, loadingMore = false, error = null) }
            try {
                // Categories and cities are optional: a role without a permission just sees an empty section.
                // The places page is not: its failure is an error (with retry), never an empty list that reads as "no places" (A-04).
                val categories = runCatching { repo.allTaxa("categories") }.getOrDefault(emptyList())
                val cities = runCatching { repo.allTaxa("cities") }.getOrDefault(emptyList())
                val page = runCatching { repo.placesPage() }
                if (gen == generation) {
                    val ok = page.getOrNull()
                    if (ok == null) {
                        page.exceptionOrNull()?.let { CrashReport.record("AdminLoad", it) }
                        _ui.update { it.copy(loading = false, categories = categories, cities = cities, error = R.string.err_load) }
                    } else {
                        placesCursor = ok.cursor
                        _ui.update {
                            it.copy(
                                loading = false, categories = categories, cities = cities,
                                places = ok.places, placesEnd = ok.endReached,
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    /** Appends the next page of places (most recently edited first). */
    fun loadMorePlaces() {
        val s = _ui.value
        if (s.loading || s.loadingMore || s.placesEnd) return
        val after = placesCursor ?: return
        val gen = generation
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true, error = null) }
            try {
                val page = repo.placesPage(after)
                if (gen == generation) {
                    placesCursor = page.cursor
                    _ui.update { it.copy(places = mergePage(it.places, page.places) { p -> p.id }, loadingMore = false, placesEnd = page.endReached) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation) _ui.update { it.copy(loadingMore = false, error = R.string.err_load) }
            }
        }
    }

    /**
     * Makes sure [id] is in the loaded list. After the process was killed with a place form open, only the first page is reloaded,
     * so a place further down is fetched alone; [onMissing] runs when it no longer exists or cannot be read.
     */
    fun ensurePlace(id: String, onMissing: () -> Unit) {
        if (_ui.value.places.any { it.id == id }) return
        viewModelScope.launch {
            try {
                val p = repo.place(id)
                if (p == null) onMissing()
                else _ui.update { s -> if (s.places.any { it.id == id }) s else s.copy(places = listOf(p) + s.places) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onMissing()
            }
        }
    }

    fun clearMessages() { _ui.update { it.copy(error = null, info = null) } }

    fun savePlace(
        context: Context, uid: String, draft: PlaceDraft, newImages: List<Uri>,
        newLogo: Uri?, newCover: Uri?, onDone: () -> Unit,
    ) {
        if (draft.name.isBlank()) { _ui.update { it.copy(error = R.string.err_name_required) }; return }
        if (draft.categoryId.isBlank() || draft.cityId.isBlank() ||
            draft.lat !in -90.0..90.0 || draft.lng !in -180.0..180.0
        ) { _ui.update { it.copy(error = R.string.err_invalid) }; return }
        if (draft.schedule?.isValid == false) { _ui.update { it.copy(error = R.string.err_hours_invalid) }; return }
        if (draft.workingHours.length > MAX_HOURS_TEXT) { _ui.update { it.copy(error = R.string.err_hours_invalid) }; return }
        val appContext = context.applicationContext
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null) }
            try {
                val images = withContext(Dispatchers.IO) {
                    PlaceImages(
                        gallery = newImages.map { ImageUtils.compress(appContext, it) },
                        logo = newLogo?.let { ImageUtils.compress(appContext, it, maxSide = 512) },
                        cover = newCover?.let { ImageUtils.compress(appContext, it, maxSide = 1600) },
                    )
                }
                repo.savePlace(uid, draft, images)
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

    fun saveTaxon(collection: String, uid: String, id: String?, name: String, active: Boolean, order: Int) {
        if (name.isBlank()) { _ui.update { it.copy(error = R.string.err_name_required) }; return }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, info = null) }
            try {
                repo.saveTaxon(collection, uid, id, name, active, order)
                _ui.update { it.copy(busy = false, info = R.string.saved_ok) }
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = errorOf(e)) }
            }
        }
    }
}
