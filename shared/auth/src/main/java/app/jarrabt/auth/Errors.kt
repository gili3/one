package app.jarrabt.auth

import androidx.annotation.StringRes
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.functions.FirebaseFunctionsException

class GoogleNotConfiguredException : Exception("default_web_client_id missing")
class ValidationException(@StringRes val resId: Int) : Exception()

@StringRes
fun mapError(e: Throwable): Int = when (e) {
    is ValidationException -> e.resId
    is GoogleNotConfiguredException -> R.string.err_google_unconfigured
    is GetCredentialCancellationException -> R.string.err_google_cancel
    is NoCredentialException -> R.string.err_no_google_account
    is FirebaseNetworkException -> R.string.err_network
    is FirebaseFunctionsException -> when (e.code) {
        FirebaseFunctionsException.Code.PERMISSION_DENIED -> R.string.err_no_permission
        FirebaseFunctionsException.Code.UNAVAILABLE -> R.string.err_network
        else -> R.string.err_generic
    }
    is FirebaseAuthException -> when (e.errorCode) {
        "ERROR_OPERATION_NOT_ALLOWED" -> R.string.err_guest_disabled
        "ERROR_USER_DISABLED" -> R.string.err_disabled
        "ERROR_EMAIL_ALREADY_IN_USE" -> R.string.err_exists
        "ERROR_WEAK_PASSWORD" -> R.string.err_weak
        "ERROR_INVALID_EMAIL" -> R.string.err_email
        "ERROR_TOO_MANY_REQUESTS" -> R.string.err_too_many
        else -> R.string.err_credentials
    }
    else -> R.string.err_generic
}
