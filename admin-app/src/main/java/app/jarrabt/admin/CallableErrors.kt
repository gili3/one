package app.jarrabt.admin

import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.FirebaseFunctionsException.Code

/** What a failed admin callable means for the screen (the server's codes and `details` strings are set in admin.ts / reports.ts / staff.ts). */
enum class CallableFailure {
    /** `ABORTED`: the author edited the experience after the moderator opened it. */
    STALE,
    /** `PERMISSION_DENIED` with `self_review`: staff cannot decide their own experience. */
    SELF_REVIEW,
    /** `PERMISSION_DENIED`: the role no longer has the permission. */
    DENIED,
    /** `FAILED_PRECONDITION` + `claimed`: another moderator holds the report. */
    REPORT_CLAIMED,
    /** `FAILED_PRECONDITION` + `already_handled`: the report was already closed. */
    REPORT_HANDLED,
    /** Any other `FAILED_PRECONDITION`. */
    PRECONDITION,
    /** `NOT_FOUND`. */
    NOT_FOUND,
    OTHER,
}

fun classifyCallable(code: Code?, details: Any?): CallableFailure = when {
    code == Code.ABORTED -> CallableFailure.STALE
    code == Code.PERMISSION_DENIED && details == "self_review" -> CallableFailure.SELF_REVIEW
    code == Code.PERMISSION_DENIED -> CallableFailure.DENIED
    code == Code.FAILED_PRECONDITION && details == "claimed" -> CallableFailure.REPORT_CLAIMED
    code == Code.FAILED_PRECONDITION && details == "already_handled" -> CallableFailure.REPORT_HANDLED
    code == Code.FAILED_PRECONDITION -> CallableFailure.PRECONDITION
    code == Code.NOT_FOUND -> CallableFailure.NOT_FOUND
    else -> CallableFailure.OTHER
}

/** Classifies any exception; only [FirebaseFunctionsException] carries a code. */
fun classifyCallable(e: Throwable): CallableFailure {
    val fe = e as? FirebaseFunctionsException
    return classifyCallable(fe?.code, fe?.details)
}
