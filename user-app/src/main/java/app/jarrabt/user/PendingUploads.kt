package app.jarrabt.user

import android.Manifest
import android.app.NotificationChannel
import android.app.PendingIntent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import androidx.core.net.toUri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.jarrabt.data.ExperienceInput
import app.jarrabt.data.ExperiencesRepository
import app.jarrabt.data.ImageUtils
import app.jarrabt.data.PlacesRepository
import app.jarrabt.data.ProgressThrottle
import app.jarrabt.data.UploadSessions
import app.jarrabt.data.progressPercent
import app.jarrabt.data.shouldRetryUpload
import app.jarrabt.data.uploadKeyFor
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
                    .put("keptPhotos", JSONArray(input.keptPhotos)).put("keptVideos", JSONArray(input.keptVideos)).put("keptVideoThumbs", JSONArray(input.keptVideoThumbs))
                    .put("tags", JSONArray(input.tags))
                    .put("eventId", input.eventId).put("eventTitle", input.eventTitle)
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
                eventId = j.optString("eventId", ""), eventTitle = j.optString("eventTitle", ""),
                // A job staged by an older version has no such list.
                keptVideoThumbs = j.optJSONArray("keptVideoThumbs")?.let { a -> List(a.length()) { a.getString(it) } }.orEmpty(),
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

    /** Progress data key: which stage the running upload is in (one of the STAGE_* values). */
    const val KEY_STAGE = "stage"
    const val STAGE_PREPARE = "prepare"
    const val STAGE_UPLOAD = "upload"

    /** Progress data keys (batch 4): bytes of the new photos confirmed by the server so far, and in total. Absent while nothing is being uploaded. */
    const val KEY_BYTES_DONE = "bytesDone"
    const val KEY_BYTES_TOTAL = "bytesTotal"

    /** Output data key of a failed job: a short technical reason the form shows, so a failure is never a mystery. */
    const val KEY_ERROR = "error"

    /** e.g. `storage code -13021 http 403: User does not have permission…`: error kind, server code and message, cut to 200 characters. */
    fun describeError(e: Throwable): String {
        val kind = when (e) {
            is com.google.firebase.storage.StorageException -> "storage code ${e.errorCode} http ${e.httpResultCode}"
            is com.google.firebase.firestore.FirebaseFirestoreException -> "firestore ${e.code}"
            else -> e.javaClass.simpleName
        }
        return "$kind: ${e.message.orEmpty()}".replace('\n', ' ').take(200)
    }

    /** T05: resumable-upload session URIs kept as tiny files inside the job folder, so they survive a process restart. */
    internal class FileSessions(private val dir: File) : UploadSessions {
        private fun file(name: String) = File(dir, "$name.session")
        override fun get(fileName: String): String? = runCatching { file(fileName).takeIf { it.exists() }?.readText()?.trim() }.getOrNull()?.ifEmpty { null }
        override fun put(fileName: String, sessionUri: String) { runCatching { file(fileName).writeText(sessionUri) } }
        override fun clear(fileName: String) { runCatching { file(fileName).delete() } }
    }

    internal class Spec(
        val uid: String, val placeId: String, val input: ExperienceInput, val photoFiles: List<File>, val videoFiles: List<File>,
    )
}

/**
 * Runs one staged upload. Transient failures (no network, timeout) retry with backoff up to `MAX_UPLOAD_ATTEMPTS`; anything else
 * fails for good. The staged folder is removed on success and on final failure; on final failure the already-uploaded files are deleted too (T02). A job whose owner is no longer signed in is dropped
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
        // T05: a long video upload runs as a foreground (notified) job so the system does not stop it after ~10 minutes. If the
        // system refuses to start one (e.g. background start restrictions), the upload continues as a normal job and resumes
        // from its saved session on the next attempt.
        try {
            setForeground(foregroundInfo())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashReport.record("ExperienceUploadForeground", e)
        }
        // T02: the job folder name is stable across retries, so the remote file names are too (a retry reuses what was uploaded).
        val uploadKey = uploadKeyFor(dir.name)
        val repo = ExperiencesRepository()
        setProgressSafe(PendingUploads.STAGE_PREPARE)
        var place: app.jarrabt.data.Place? = null // for the failure notification only
        return try {
            place = PlacesRepository().place(spec.placeId) ?: run { dir.deleteRecursively(); notifyFailed(null); return Result.failure() }
            val images = withContext(Dispatchers.IO) { spec.photoFiles.map { it.readBytes() } }
            // T31: a clip is shrunk first; any failure there uploads the original, and a retry reuses the earlier outcome.
            val videos = spec.videoFiles.map { VideoCompressor.prepare(applicationContext, it) }
            // T21: the poster comes from the file that is uploaded; no frame means no poster, never a failed post.
            val thumbs = spec.videoFiles.mapIndexed { i, original -> VideoThumbnail.prepare(original, videos[i]) }
            setProgressSafe(PendingUploads.STAGE_UPLOAD)
            val throttle = ProgressThrottle()
            repo.save(
                spec.uid, place, spec.input, images, videos.map { it.toUri() },
                newVideoThumbs = thumbs, uploadKey = uploadKey, sessions = PendingUploads.FileSessions(dir),
                onProgress = { done, total -> publishBytes(throttle, done, total) },
            )
            dir.deleteRecursively()
            Analytics.log(AnalyticsEvent.UPLOAD_OK, mapOf("attempts" to (runAttemptCount + 1)))
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashReport.record("ExperienceUpload", e)
            if (shouldRetryUpload(runAttemptCount, e)) Result.retry()
            else {
                // Final failure: remove the files earlier attempts left in Storage, then the staged copy.
                repo.discardUploads(spec.uid, spec.placeId, uploadKey, spec.photoFiles.size, spec.videoFiles.size)
                dir.deleteRecursively()
                notifyFailed(place?.name)
                Analytics.log(AnalyticsEvent.UPLOAD_FAILED, mapOf("kind" to uploadErrorKind(e), "attempts" to (runAttemptCount + 1)))
                Result.failure(workDataOf(PendingUploads.KEY_ERROR to PendingUploads.describeError(e)))
            }
        }
    }

    private suspend fun setProgressSafe(stage: String) {
        try {
            setProgress(workDataOf(PendingUploads.KEY_STAGE to stage))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // progress is cosmetic: never fail an upload over it
        }
    }

    /** Batch 4: real progress. The form reads the bytes from the work's progress data; the notification shows the same percentage. Cosmetic: a failure here never fails the upload. */
    private fun publishBytes(throttle: ProgressThrottle, done: Long, total: Long) {
        val pct = progressPercent(done, total)
        if (!throttle.shouldPublish(pct, System.currentTimeMillis())) return
        runCatching {
            setProgressAsync(
                workDataOf(
                    PendingUploads.KEY_STAGE to PendingUploads.STAGE_UPLOAD,
                    PendingUploads.KEY_BYTES_DONE to done, PendingUploads.KEY_BYTES_TOTAL to total,
                ),
            )
        }
        runCatching { applicationContext.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, foregroundInfo(pct).notification) }
    }

    /** T17: tells the person the upload is gone for good (the staged copy is deleted), so they can submit again. Silent without the notification permission. */
    private fun notifyFailed(placeName: String?) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(FAILED_CHANNEL_ID, ctx.getString(R.string.upload_failed_channel_name), NotificationManager.IMPORTANCE_DEFAULT),
            )
            val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
                PendingIntent.getActivity(ctx, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val text = if (placeName.isNullOrBlank()) ctx.getString(R.string.upload_failed_text)
            else ctx.getString(R.string.upload_failed_text_place, placeName)
            val notification = NotificationCompat.Builder(ctx, FAILED_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle(ctx.getString(R.string.upload_failed_title))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            // Unique per job so two failures do not replace each other.
            ctx.getSystemService(NotificationManager::class.java).notify(id.hashCode(), notification)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = foregroundInfo()

    private fun foregroundInfo(percent: Int? = null): ForegroundInfo {
        val ctx = applicationContext
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, ctx.getString(R.string.upload_channel_name), NotificationManager.IMPORTANCE_LOW),
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle(ctx.getString(R.string.upload_notification_title))
            .setContentText(ctx.getString(R.string.upload_notification_text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply { if (percent != null) setProgress(100, percent, false) else setProgress(0, 0, true) }
            .build()
        return ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private companion object {
        const val CHANNEL_ID = "experience_uploads"
        const val NOTIFICATION_ID = 4101
        const val FAILED_CHANNEL_ID = "experience_upload_failed"
    }
}
