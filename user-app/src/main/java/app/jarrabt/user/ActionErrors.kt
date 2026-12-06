package app.jarrabt.user

import androidx.annotation.StringRes
import app.jarrabt.data.RateLimitedException
import com.google.firebase.functions.FirebaseFunctionsException.Code

/** T11: a write stopped by the per-user rate limit gets its own message; any other failure keeps the generic one. */
@StringRes
fun actionErrorFor(e: Throwable): Int = if (e is RateLimitedException) R.string.err_rate_limited else R.string.err_action

/** `suggestPlace` failures (T09: `unavailable` with details `maintenance` while maintenance mode is on). */
@StringRes
fun suggestionErrorFor(code: Code?, details: Any?): Int = when {
    code == Code.UNAVAILABLE && details == "maintenance" -> R.string.err_sug_maintenance
    code == Code.PERMISSION_DENIED || code == Code.UNAUTHENTICATED -> R.string.err_sug_guest
    code == Code.FAILED_PRECONDITION -> R.string.err_sug_verify
    code == Code.RESOURCE_EXHAUSTED -> R.string.err_sug_limit
    code == Code.ALREADY_EXISTS -> R.string.err_sug_duplicate
    code == Code.INVALID_ARGUMENT -> R.string.err_sug_invalid
    else -> R.string.err_sug_generic
}
