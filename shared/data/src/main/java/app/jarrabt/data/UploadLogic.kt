package app.jarrabt.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.storage.StorageException
import java.io.IOException
import java.util.UUID

/** Background uploads give up after this many attempts (WorkManager `runAttemptCount` starts at 0). */
const val MAX_UPLOAD_ATTEMPTS = 5

/** One unique background upload per user and place, so a second submit cannot race the first. */
fun uploadWorkName(placeId: String, uid: String) = "exp-upload_${placeId}_$uid"

/** True for failures that a later attempt can fix (no network, timeout, server busy); everything else is final. */
fun isTransientUploadError(e: Throwable): Boolean = when (e) {
    is FirebaseNetworkException, is IOException -> true
    is FirebaseFirestoreException -> e.code in setOf(
        FirebaseFirestoreException.Code.UNAVAILABLE,
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
        FirebaseFirestoreException.Code.ABORTED,
    )
    is StorageException -> e.errorCode == StorageException.ERROR_RETRY_LIMIT_EXCEEDED
    else -> false
}

/** Whether a failed attempt number [attempt] (0-based) is retried or the upload is dropped. */
fun shouldRetryUpload(attempt: Int, e: Throwable): Boolean = attempt + 1 < MAX_UPLOAD_ATTEMPTS && isTransientUploadError(e)

/**
 * T02: a stable key per staged upload job (32 hex chars, derived from the job folder name). Every retry of the same job
 * uses the same remote file names, so a retry can find what an earlier attempt already uploaded instead of adding a copy.
 */
fun uploadKeyFor(jobName: String): String = UUID.nameUUIDFromBytes(jobName.toByteArray()).toString().replace("-", "")

/** Remote file name of the [index]-th new photo (`p`), video (`v`) or video poster (`t`, T21) of a job; matches the storage.rules name pattern. */
fun uploadFileName(key: String, kind: Char, index: Int): String {
    require(kind == 'p' || kind == 'v' || kind == 't') { "kind must be p, v or t" }
    return "${key}_$kind$index." + if (kind == 'v') "mp4" else "jpg"
}

/**
 * T05: whether a picked video may be uploaded. storage.rules accept `size < 50 MB` (strictly), so a file of exactly 50 MB is
 * refused by the server after a long upload; the client must refuse it up front. Unknown size is refused too.
 */
fun isVideoSizeAllowed(sizeBytes: Long?): Boolean = sizeBytes != null && sizeBytes > 0 && sizeBytes < MAX_EXPERIENCE_VIDEO_BYTES

/**
 * T05: remembers the resumable-upload session of a large file between attempts (and process restarts), so a retry continues
 * where the connection dropped instead of sending the whole video again. Values are the session URI as a string.
 */
interface UploadSessions {
    fun get(fileName: String): String?
    fun put(fileName: String, sessionUri: String)
    fun clear(fileName: String)
}
