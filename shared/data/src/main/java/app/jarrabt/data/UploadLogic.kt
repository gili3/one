package app.jarrabt.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.storage.StorageException
import java.io.IOException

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
