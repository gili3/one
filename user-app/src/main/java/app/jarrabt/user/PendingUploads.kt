package app.jarrabt.user

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.jarrabt.data.ExperienceInput
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.shouldRetryUpload
import app.jarrabt.data.uploadWorkName
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Experience uploads that survive leaving the screen and process death (U-03).
 *
 * The form stages everything in `files/pending_uploads/<job>/` (compressed photos, the video copied from the picker, and a small
 * `spec.json`), then enqueues a unique [ExperienceUploadWorker] that needs a network. The staged copy is needed because picker
 * Uris lose their permission once the process dies, and WorkManager input is capped at 10 KB.
 */
object PendingUploads {
    private const val ROOT = "pending_uploads"
    private const val SPEC = "spec.json"
    private const val KEY_DIR = "dir"
    private const val STALE_AFTER_MS = 7L * 24 * 60 * 60 * 1000

    /** Copies the inputs into a new job folder and enqueues the upload. Blocking IO: call from `Dispatchers.IO`. */
    fun stageAndEnqueue(
        context: Context, uid: String, placeId: String, input: ExperienceInput, photos: List<Uri>, videos: List<Uri>,
    ) {
        val app = context.applicationContext
        sweepStale(app)
        val dir = File(app.filesDir, "$ROOT/${placeId}_${uid}_${System.currentTimeMillis()}")
        try {
            check(dir.mkdirs())
            photos.forEachIndexed { i, uri -> File(dir, "p$i.jpg").writeBytes(ImageUtils.compress(app, uri)) }
            videos.forEachIndexed { i, uri ->
                val ins = checkNotNull(app.contentResolver.openInputStream(uri)) { "cannot read video" }
                ins.use { src -> File(dir, "v$i.mp4").outputStream().use { src.copyTo(it) } }
            }
            File(dir, SPEC).writeText(
                JSONObject()
                    .put("uid", uid).put("placeId", placeId)
                    .put("text", input.text).put("rating", input.rating).put("visitDateMillis", input.visitDateMillis)
                    .put("keptPhotos", JSONArray(input.keptPhotos)).put("keptVideos", JSONArray(input.keptVideos))
                    .put("tags", JSONArray(input.tags))
                    .put("photos", photos.size).put("videos", videos.size)
                    .toString(),
            )
            val request = OneTimeWorkRequestBuilder<ExperienceUploadWorker>()
                .setInputData(workDataOf(KEY_DIR to dir.absolutePath))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            // KEEP: the form refuses a new submit while one is unfinished, so there is never a second job to drop.
            WorkManager.getInstance(app).enqueueUniqueWork(uploadWorkName(placeId, uid), ExistingWorkPolicy.KEEP, request)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    internal fun read(dir: File): Spec? = runCatching {
        val j = JSONObject(File(dir, SPEC).readText())
        fun strings(name: String) = j.getJSONArray(name).let { a -> List(a.length()) { a.getString(it) } }
        Spec(
            uid = j.getString("uid"), placeId = j.getString("placeId"),
            input = ExperienceInput(
                text = j.getString("text"), rating = j.getInt("rating"), visitDateMillis = j.getLong("visitDateMillis"),
                keptPhotos = strings("keptPhotos"), keptVideos = strings("keptVideos"), tags = strings("tags"),
            ),
            photoFiles = List(j.getInt("photos")) { File(dir, "p$it.jpg") },
            videoFiles = List(j.getInt("videos")) { File(dir, "v$it.mp4") },
        )
    }.getOrNull()

    internal fun dirOf(path: String?) = path?.let(::File)

    /** Folders of jobs that were abandoned (crash between staging and enqueue, or a job WorkManager pruned long ago). */
    private fun sweepStale(app: Context) {
        val cutoff = System.currentTimeMillis() - STALE_AFTER_MS
        File(app.filesDir, ROOT).listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    }

    internal fun inputKey() = KEY_DIR

    internal class Spec(
        val uid: String, val placeId: String, val input: ExperienceInput, val photoFiles: List<File>, val videoFiles: List<File>,
    )
}

/**
 * Runs one staged upload. Transient failures (no network, timeout) retry with backoff up to `MAX_UPLOAD_ATTEMPTS`; anything else
 * fails for good. The staged folder is removed on success and on final failure. A job whose owner is no longer signed in is dropped
 * so one account's experience is never written by another (U-01).
 */
class ExperienceUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val dir = PendingUploads.dirOf(inputData.getString(PendingUploads.inputKey())) ?: return Result.failure()
        val spec = PendingUploads.read(dir)
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (spec == null || uid != spec.uid) {
            dir.deleteRecursively()
            return Result.failure()
        }
        return try {
            val place = PlacesRepository().place(spec.placeId) ?: run { dir.deleteRecursively(); return Result.failure() }
            val images = withContext(Dispatchers.IO) { spec.photoFiles.map { it.readBytes() } }
            ExperiencesRepository().save(spec.uid, place, spec.input, images, spec.videoFiles.map { it.toUri() })
            dir.deleteRecursively()
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashReport.record("ExperienceUpload", e)
            if (shouldRetryUpload(runAttemptCount, e)) Result.retry()
            else { dir.deleteRecursively(); Result.failure() }
        }
    }
}
