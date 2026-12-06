package app.jarrabt.user

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperienceInput
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.MAX_EXPERIENCE_PHOTOS
import app.jarrabt.data.MAX_EXPERIENCE_VIDEOS
import app.jarrabt.data.MAX_EXPERIENCE_TEXT
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.isVideoSizeAllowed
import app.jarrabt.data.uploadWorkName
import app.jarrabt.data.toggleExperienceTag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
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
    val keptVideos: List<String> = emptyList(),
    /** T21: poster of the kept video; dropped together with it. */
    val keptVideoThumbs: List<String> = emptyList(),
    val newVideos: List<Uri> = emptyList(),
    val tags: List<String> = emptyList(),
    val saving: Boolean = false,
    /** An earlier upload of this experience is still queued or running in the background. */
    val uploading: Boolean = false,
    /** The last background upload ended for good without saving; the person has to submit again. */
    val uploadFailed: Boolean = false,
    val done: Boolean = false,
    @StringRes val error: Int? = null,
) {
    val photoCount get() = keptPhotos.size + newPhotos.size
    val videoCount get() = keptVideos.size + newVideos.size
    val canSubmit get() = !saving && !uploading && place != null && rating in 1..5 && text.length <= MAX_EXPERIENCE_TEXT
}

class ExperienceFormViewModel(
    private val placeId: String,
    private val uid: String,
    /** T28-5: set when the form was opened from an event the person attended. */
    private val eventId: String = "",
    private val eventTitle: String = "",
    private val places: PlacesRepository = PlacesRepository(),
    private val repo: ExperiencesRepository = ExperiencesRepository(),
) : ViewModel() {
    private val _ui = MutableStateFlow(ExperienceFormUi())
    val ui: StateFlow<ExperienceFormUi> = _ui.asStateFlow()

    init { load() }

    // The ViewModel outlives the screen (Activity scope). After a successful submit/delete the screen closes itself,
    // so `done` must be consumed and the next open must start from fresh data instead of closing immediately.
    private var stale = false
    fun consumeDone() { stale = true; _ui.update { it.copy(done = false) } }
    fun refreshIfStale() { if (stale) { stale = false; load() } }

    fun load() {
        viewModelScope.launch {
            // The upload flags come from the WorkManager watcher, which only emits on change, so a reload must keep them.
            val up = _ui.value.uploading
            val failed = _ui.value.uploadFailed
            _ui.value = ExperienceFormUi(loading = true, uploading = up, uploadFailed = failed)
            try {
                val place = places.place(placeId)
                val mine: Experience? = if (place != null) repo.mine(placeId, uid) else null
                _ui.value = ExperienceFormUi(
                    loading = false, place = place, isEdit = mine != null, uploading = up, uploadFailed = failed,
                    rating = mine?.rating ?: 0, text = mine?.text.orEmpty(),
                    visitDateMillis = mine?.visitDateMillis?.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    keptPhotos = mine?.photos.orEmpty(),
                    keptVideos = mine?.videos.orEmpty(),
                    keptVideoThumbs = mine?.videoThumbs.orEmpty(),
                    tags = mine?.tags.orEmpty(),
                    error = if (place == null) R.string.place_not_found else null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _ui.value = ExperienceFormUi(loading = false, uploading = up, uploadFailed = failed, error = R.string.err_load)
            }
        }
    }

    private var watcher: Job? = null

    /** Follows the background upload of this experience (idempotent): blocks a second submit while one is unfinished. */
    fun watchUploads(context: Context) {
        if (watcher != null) return
        val flow = WorkManager.getInstance(context.applicationContext).getWorkInfosForUniqueWorkFlow(uploadWorkName(placeId, uid))
        watcher = viewModelScope.launch {
            flow.collect { infos ->
                val last = infos.lastOrNull()
                _ui.update { it.copy(uploading = last != null && !last.state.isFinished, uploadFailed = last?.state == WorkInfo.State.FAILED) }
            }
        }
    }

    fun setRating(r: Int) = _ui.update { it.copy(rating = r) }
    fun setText(t: String) = _ui.update { it.copy(text = t.take(MAX_EXPERIENCE_TEXT)) }
    fun toggleTag(key: String) = _ui.update { it.copy(tags = toggleExperienceTag(it.tags, key)) }
    fun setDate(millis: Long) = _ui.update { it.copy(visitDateMillis = millis) }
    fun removeKept(url: String) = _ui.update { it.copy(keptPhotos = it.keptPhotos - url) }
    fun removeNew(uri: Uri) = _ui.update { it.copy(newPhotos = it.newPhotos - uri) }
    fun removeKeptVideo(url: String) = _ui.update { it.copy(keptVideos = it.keptVideos - url, keptVideoThumbs = emptyList(), error = null) }
    fun removeNewVideo(uri: Uri) = _ui.update { it.copy(newVideos = it.newVideos - uri, error = null) }

    /** Accepts one MP4 below the storage-rule size limit ([isVideoSizeAllowed]); anything else shows an error instead of failing at upload time. */
    fun addVideo(context: Context, uri: Uri?) {
        if (uri == null || _ui.value.videoCount >= MAX_EXPERIENCE_VIDEOS) return
        val resolver = context.applicationContext.contentResolver
        if (resolver.getType(uri) != "video/mp4") {
            _ui.update { it.copy(error = R.string.err_video_type) }
            return
        }
        val size = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
        if (!isVideoSizeAllowed(size)) {
            _ui.update { it.copy(error = R.string.err_video_size) }
            return
        }
        _ui.update { it.copy(newVideos = listOf(uri), error = null) }
    }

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
                // Everything is copied into the app's own storage and uploaded by WorkManager, so leaving the screen
                // (or the app being killed) does not lose the experience.
                val input = ExperienceInput(s.text, s.rating, s.visitDateMillis, s.keptPhotos, s.keptVideos, s.tags, eventId, eventTitle, keptVideoThumbs = s.keptVideoThumbs)
                withContext(Dispatchers.IO) { PendingUploads.stageAndEnqueue(app, uid, place.id, input, s.newPhotos, s.newVideos) }
                Toast.makeText(app, R.string.exp_upload_queued, Toast.LENGTH_LONG).show()
                _ui.update { it.copy(saving = false, uploadFailed = false, done = true) }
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
