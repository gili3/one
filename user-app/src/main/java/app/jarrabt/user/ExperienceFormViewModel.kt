package app.jarrabt.user

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.jarrabt.data.Experience
import app.jarrabt.data.ExperienceDraft
import app.jarrabt.data.isDraftWorthSaving
import app.jarrabt.data.progressPercent
import app.jarrabt.data.ExperienceInput
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.MAX_EXPERIENCE_PHOTOS
import app.jarrabt.data.MAX_EXPERIENCE_VIDEOS
import app.jarrabt.data.VIDEO_ENABLED
import app.jarrabt.data.MAX_EXPERIENCE_TEXT
import app.jarrabt.data.Place
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.RatingsRepository
import app.jarrabt.data.hasRequiredPhotos
import app.jarrabt.data.isVideoSizeAllowed
import app.jarrabt.data.uploadWorkName
import app.jarrabt.data.toggleExperienceTag
import app.jarrabt.data.visibleRejectReason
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
    /** Reviewer's reason when the experience being edited was rejected (null otherwise); shown above the form. */
    val rejectReason: String? = null,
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
    /** Stage of the running upload (PendingUploads.STAGE_*), null while queued or unknown. */
    val uploadStage: String? = null,
    /** How many attempts the running upload has already made; above 0 it is waiting to retry. */
    val uploadAttempt: Int = 0,
    /** Batch 4: 0..100 of the new photos' bytes confirmed by the server; null while nothing is being sent (or the size is not known yet). */
    val uploadPercent: Int? = null,
    /** Batch 4: the fields were filled from a saved draft of this place; the form offers to discard it. */
    val draftRestored: Boolean = false,
    /** Short technical reason of the last final failure, shown under the failure message. */
    val uploadError: String? = null,
    val done: Boolean = false,
    @StringRes val error: Int? = null,
) {
    val photoCount get() = keptPhotos.size + newPhotos.size
    val videoCount get() = keptVideos.size + newVideos.size
    /** S5: the rules refuse an experience without a photo (and, for a legacy one, an edit that leaves it without), so the button waits for one. */
    val needsPhoto get() = !hasRequiredPhotos(photoCount)
    val canSubmit get() = !saving && !uploading && place != null && rating in 1..5 && !needsPhoto && text.length <= MAX_EXPERIENCE_TEXT
}

private const val DRAFT_DELAY_MS = 1000L

class ExperienceFormViewModel(
    private val placeId: String,
    private val uid: String,
    /** T28-5: set when the form was opened from an event the person attended. */
    private val eventId: String = "",
    private val eventTitle: String = "",
    private val places: PlacesRepository = PlacesRepository(),
    private val repo: ExperiencesRepository = ExperiencesRepository(),
    /** Batch 4: where a half-written new experience is kept; null (tests) disables drafts. */
    private val drafts: ExperienceDrafts? = null,
    /** S5: the user's quick rating of the place; when it exists its stars start the form (they are what the place average counts). */
    private val ratings: RatingsRepository = RatingsRepository(),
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
                // A failed read just falls back to the experience's own copy of the stars.
                val rated: Int? = if (place != null) runCatching { ratings.mine(placeId, uid) }.getOrNull() else null
                // A draft only ever fills a NEW experience; once one exists (saved or uploaded) any leftover draft is stale.
                val draft = if (mine == null) drafts?.load(uid, placeId) else null
                if (mine != null) drafts?.clear(uid, placeId)
                _ui.value = ExperienceFormUi(
                    loading = false, place = place, isEdit = mine != null, uploading = up, uploadFailed = failed,
                    rejectReason = mine?.let { visibleRejectReason(it.status, it.rejectReason) },
                    rating = rated ?: mine?.rating ?: draft?.rating ?: 0, text = mine?.text ?: draft?.text.orEmpty(),
                    visitDateMillis = mine?.visitDateMillis?.takeIf { it > 0 } ?: draft?.visitDateMillis?.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    draftRestored = draft != null,
                    keptPhotos = mine?.photos.orEmpty(),
                    keptVideos = mine?.videos.orEmpty(),
                    keptVideoThumbs = mine?.videoThumbs.orEmpty(),
                    tags = mine?.tags ?: draft?.tags.orEmpty(),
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

    /** True once this screen submitted an upload: only then does a finished job close the form (an old finished job must not). */
    private var submittedHere = false

    /** Follows the background upload of this experience (idempotent): blocks a second submit while one is unfinished. */
    fun watchUploads(context: Context) {
        if (watcher != null) return
        val flow = WorkManager.getInstance(context.applicationContext).getWorkInfosForUniqueWorkFlow(uploadWorkName(placeId, uid))
        watcher = viewModelScope.launch {
            flow.collect { infos ->
                val last = infos.lastOrNull()
                _ui.update {
                    it.copy(
                        uploading = last != null && !last.state.isFinished,
                        uploadFailed = last?.state == WorkInfo.State.FAILED,
                        uploadStage = last?.progress?.getString(PendingUploads.KEY_STAGE),
                        uploadAttempt = last?.runAttemptCount ?: 0,
                        uploadPercent = last?.takeIf { !it.state.isFinished }?.progress?.let { p ->
                            val total = p.getLong(PendingUploads.KEY_BYTES_TOTAL, 0L)
                            if (total > 0L) progressPercent(p.getLong(PendingUploads.KEY_BYTES_DONE, 0L), total) else null
                        },
                        uploadError = if (last?.state == WorkInfo.State.FAILED) last.outputData.getString(PendingUploads.KEY_ERROR) else null,
                        // The experience is saved: close the form once, only if this screen is the one that submitted it.
                        done = it.done || (submittedHere && last?.state == WorkInfo.State.SUCCEEDED),
                    )
                }
                if (submittedHere && last?.state == WorkInfo.State.SUCCEEDED) clearDraft()
                if (submittedHere && last != null && last.state.isFinished) submittedHere = false
            }
        }
    }

    fun setRating(r: Int) { _ui.update { it.copy(rating = r) }; scheduleDraftSave() }
    fun setText(t: String) { _ui.update { it.copy(text = t.take(MAX_EXPERIENCE_TEXT)) }; scheduleDraftSave() }
    fun toggleTag(key: String) { _ui.update { it.copy(tags = toggleExperienceTag(it.tags, key)) }; scheduleDraftSave() }
    fun setDate(millis: Long) { _ui.update { it.copy(visitDateMillis = millis) }; scheduleDraftSave() }

    private var draftJob: Job? = null

    /** Writes the draft a second after the last change (not per keystroke). Only a NEW experience has a draft; an edit already has its stored version. */
    private fun scheduleDraftSave() {
        val store = drafts ?: return
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            kotlinx.coroutines.delay(DRAFT_DELAY_MS)
            val s = _ui.value
            if (s.loading || s.isEdit) return@launch
            if (isDraftWorthSaving(s.rating, s.text, s.tags)) {
                store.save(uid, placeId, ExperienceDraft(s.rating, s.text, s.tags, s.visitDateMillis, System.currentTimeMillis()))
            } else store.clear(uid, placeId)
        }
    }

    /** Removes the saved draft (after the upload succeeded, or when the person discards it). */
    private fun clearDraft() {
        draftJob?.cancel()
        drafts?.clear(uid, placeId)
    }

    /** «تجاهل المسودة»: empties the restored fields and deletes the saved draft. */
    fun discardDraft() {
        clearDraft()
        _ui.update { it.copy(rating = 0, text = "", tags = emptyList(), visitDateMillis = System.currentTimeMillis(), draftRestored = false) }
    }
    fun removeKept(url: String) = _ui.update { it.copy(keptPhotos = it.keptPhotos - url) }
    fun removeNew(uri: Uri) = _ui.update { it.copy(newPhotos = it.newPhotos - uri) }
    fun removeKeptVideo(url: String) = _ui.update { it.copy(keptVideos = it.keptVideos - url, keptVideoThumbs = emptyList(), error = null) }
    fun removeNewVideo(uri: Uri) = _ui.update { it.copy(newVideos = it.newVideos - uri, error = null) }

    /** Accepts one MP4 below the storage-rule size limit ([isVideoSizeAllowed]); anything else shows an error instead of failing at upload time. */
    fun addVideo(context: Context, uri: Uri?) {
        if (!VIDEO_ENABLED || uri == null || _ui.value.videoCount >= MAX_EXPERIENCE_VIDEOS) return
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
                Analytics.log(AnalyticsEvent.EXPERIENCE_SUBMIT, mapOf("photos" to s.newPhotos.size, "has_text" to s.text.isNotBlank()))
                // Stay on the form: the person watches the upload here, and the form closes by itself when it succeeds.
                submittedHere = true
                _ui.update { it.copy(saving = false, uploading = true, uploadFailed = false, uploadError = null, uploadStage = null, uploadAttempt = 0) }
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
