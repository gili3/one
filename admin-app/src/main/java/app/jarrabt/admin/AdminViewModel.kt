package app.jarrabt.admin

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.AdminRepository
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.Place
import app.jarrabt.data.PlaceDraft
import app.jarrabt.data.PlaceImages
import app.jarrabt.data.Taxon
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
    val busy: Boolean = false,
    @StringRes val error: Int? = null,
    val errorDetail: String? = null,
    @StringRes val info: Int? = null,
)

class AdminViewModel(private val repo: AdminRepository) : ViewModel() {
    constructor() : this(AdminRepository())

    private val _ui = MutableStateFlow(AdminUi())
    val ui: StateFlow<AdminUi> = _ui.asStateFlow()

    init { reload() }

    private fun errorOf(e: Exception): Int {
        Log.e("AdminSave", "save failed: ${e::class.java.simpleName}: ${e.message}", e)
        return when {
            e is FirebaseFirestoreException && e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> R.string.err_no_permission
            e is StorageException && (e.errorCode == StorageException.ERROR_NOT_AUTHORIZED ||
                e.errorCode == StorageException.ERROR_NOT_AUTHENTICATED) -> R.string.err_storage_denied
            e is StorageException && (e.errorCode == StorageException.ERROR_BUCKET_NOT_FOUND ||
                e.errorCode == StorageException.ERROR_PROJECT_NOT_FOUND) -> R.string.err_storage_setup
            e is StorageException -> R.string.err_storage_other
            else -> R.string.err_save
        }
    }

    /** Temporary diagnostics: exact exception shown under the error message. */
    private fun detailOf(e: Exception): String {
        val cause = e.cause?.let { " | سبب: ${it::class.java.simpleName}: ${it.message}" }.orEmpty()
        val storage = (e as? StorageException)?.let { " | storageCode=${it.errorCode} http=${it.httpResultCode}" }.orEmpty()
        return "${e::class.java.simpleName}: ${e.message}$storage$cause".take(400)
    }

    fun reload() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null, errorDetail = null) }
            try {
                // Each list is optional: a role without a permission just sees an empty section.
                val categories = runCatching { repo.allTaxa("categories") }.getOrDefault(emptyList())
                val cities = runCatching { repo.allTaxa("cities") }.getOrDefault(emptyList())
                val places = runCatching { repo.allPlaces() }.getOrDefault(emptyList())
                _ui.update { it.copy(loading = false, categories = categories, cities = cities, places = places) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(loading = false, error = R.string.err_load) }
            }
        }
    }

    fun clearMessages() { _ui.update { it.copy(error = null, errorDetail = null, info = null) } }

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
            _ui.update { it.copy(busy = true, error = null, errorDetail = null, info = null) }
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
                _ui.update { it.copy(busy = false, error = errorOf(e), errorDetail = detailOf(e)) }
            }
        }
    }

    fun saveTaxon(collection: String, uid: String, id: String?, name: String, active: Boolean, order: Int) {
        if (name.isBlank()) { _ui.update { it.copy(error = R.string.err_name_required) }; return }
        viewModelScope.launch {
            _ui.update { it.copy(busy = true, error = null, errorDetail = null, info = null) }
            try {
                repo.saveTaxon(collection, uid, id, name, active, order)
                _ui.update { it.copy(busy = false, info = R.string.saved_ok) }
                reload()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(busy = false, error = errorOf(e), errorDetail = detailOf(e)) }
            }
        }
    }
}
