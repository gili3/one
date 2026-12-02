package app.jarrabt.user

import android.content.Context
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperienceInput
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.MAX_EXPERIENCE_PHOTOS
import app.jarrabt.data.MAX_EXPERIENCE_TEXT
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ExperienceFormUi(
    val loading: Boolean = true,
    val place: Place? = null,
    val isEdit: Boolean = false,
    val rating: Int = 0,
    val text: String = "",
    val visitDateMillis: Long = System.currentTimeMillis(),
    val keptPhotos: List<String> = emptyList(),
    val newPhotos: List<Uri> = emptyList(),
    val saving: Boolean = false,
    val done: Boolean = false,
    @StringRes val error: Int? = null,
) {
    val photoCount get() = keptPhotos.size + newPhotos.size
    val canSubmit get() = !saving && place != null && rating in 1..5 && text.length <= MAX_EXPERIENCE_TEXT
}

class ExperienceFormViewModel(
    private val placeId: String,
    private val uid: String,
    private val places: PlacesRepository = PlacesRepository(),
    private val repo: ExperiencesRepository = ExperiencesRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(ExperienceFormUi())
    val ui: StateFlow<ExperienceFormUi> = _ui.asStateFlow()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _ui.value = ExperienceFormUi(loading = true)
            try {
                val place = places.place(placeId)
                val mine: Experience? = if (place != null) repo.mine(placeId, uid) else null
                _ui.value = ExperienceFormUi(
                    loading = false, place = place, isEdit = mine != null,
                    rating = mine?.rating ?: 0, text = mine?.text.orEmpty(),
                    visitDateMillis = mine?.visitDateMillis?.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    keptPhotos = mine?.photos.orEmpty(),
                    error = if (place == null) R.string.place_not_found else null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = ExperienceFormUi(loading = false, error = R.string.err_load)
            }
        }
    }

    fun setRating(r: Int) = _ui.update { it.copy(rating = r) }
    fun setText(t: String) = _ui.update { it.copy(text = t.take(MAX_EXPERIENCE_TEXT)) }
    fun setDate(millis: Long) = _ui.update { it.copy(visitDateMillis = millis) }
    fun removeKept(url: String) = _ui.update { it.copy(keptPhotos = it.keptPhotos - url) }
    fun removeNew(uri: Uri) = _ui.update { it.copy(newPhotos = it.newPhotos - uri) }
    fun addPhotos(uris: List<Uri>) = _ui.update {
        it.copy(newPhotos = (it.newPhotos + uris).distinct().take(MAX_EXPERIENCE_PHOTOS - it.keptPhotos.size))
    }

    fun submit(context: Context) {
        val s = _ui.value
        val place = s.place ?: return
        if (!s.canSubmit) return
        val app = context.applicationContext
        viewModelScope.launch {
            _ui.update { it.copy(saving = true, error = null) }
            try {
                val images = withContext(Dispatchers.IO) { s.newPhotos.map { ImageUtils.compress(app, it) } }
                repo.save(uid, place, ExperienceInput(s.text, s.rating, s.visitDateMillis, s.keptPhotos), images)
                _ui.update { it.copy(saving = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(saving = false, error = R.string.err_save_experience) }
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            _ui.update { it.copy(saving = true, error = null) }
            try {
                repo.delete(uid, placeId)
                _ui.update { it.copy(saving = false, done = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.update { it.copy(saving = false, error = R.string.err_save_experience) }
            }
        }
    }
}
